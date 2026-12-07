package net.openid.conformance.openid.ssf.capability;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import net.openid.conformance.condition.Condition;
import net.openid.conformance.condition.ConditionError;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.openid.ssf.RECCoSsfEvents;
import net.openid.conformance.openid.ssf.SsfEvent;
import net.openid.conformance.openid.ssf.SsfEvents;
import net.openid.conformance.openid.ssf.conditions.events.OIDSSFSecurityEvent;
import net.openid.conformance.testmodule.Command;
import net.openid.conformance.testmodule.ConditionCallBuilder;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;
import net.openid.conformance.testmodule.capability.CapabilityHost;
import net.openid.conformance.testmodule.endpoint.Channel;
import net.openid.conformance.testmodule.endpoint.EndpointDispatcher;
import net.openid.conformance.testmodule.endpoint.EndpointRequest;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Drives the mounted transmitter through an {@link EndpointDispatcher} the way a hosting module
 * would, with a host that runs conditions directly and a local HTTPS server as the receiver.
 */
public class SsfTransmitterCapability_UnitTest {

	private static final String ISSUER = "https://suite.example/test/a/recco";

	private final Environment env = new Environment();
	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();
	private final List<String> failedConditions = new ArrayList<>();
	private final List<Callable<?>> backgroundTasks = new ArrayList<>();
	private final List<String> authorizedPaths = new ArrayList<>();
	private final List<String> acknowledgedJtis = new ArrayList<>();
	private final List<String> receivedSets = new CopyOnWriteArrayList<>();
	private final List<String> createdStreams = new ArrayList<>();

	private HttpsServer receiver;
	private SsfTransmitterCapability transmitter;
	private EndpointDispatcher dispatcher;

	private final CapabilityHost host = new CapabilityHost() {

		@Override
		public Environment env() {
			return env;
		}

		@Override
		public void call(ConditionCallBuilder call) {
			try {
				Condition condition = call.getCondition() != null ? call.getCondition()
					: call.getConditionClass().getDeclaredConstructor().newInstance();
				condition.setProperties("UNIT-TEST", eventLog, call.getOnFail(), call.getRequirements());
				condition.execute(env);
			} catch (ConditionError e) {
				failedConditions.add(call.getConditionClass().getSimpleName());
				if (call.isStopOnFailure()) {
					throw new IllegalStateException(e);
				}
			} catch (ReflectiveOperationException e) {
				throw new IllegalStateException(e);
			}
		}

		@Override
		public void call(Command command) {
			command.getEnvCommands().forEach(c -> c.accept(env));
		}

		@Override
		public <T> T whileRunning(Supplier<T> work) {
			return work.get();
		}

		@Override
		public void runInBackground(Callable<?> work, long delay, TimeUnit unit) {
			backgroundTasks.add(work);
		}

		@Override
		public boolean isTestOver() {
			return false;
		}

		@Override
		public void exposeEnvString(String key, String envObject, String path) {
		}

		@Override
		public void log(String message, JsonObject details) {
		}

		@Override
		public Object unexpectedRequest(String path, JsonObject requestParts) {
			return "unexpected:" + path;
		}

		@Override
		public String testId() {
			return "UNIT-TEST";
		}
	};

	@BeforeEach
	public void setUp() throws Exception {
		// what a FAPI 2.0 host has in its environment: one PS256 signing key and an encryption key
		RSAKey signingKey = new RSAKeyGenerator(2048).keyID("sig-1").keyUse(KeyUse.SIGNATURE).algorithm(JWSAlgorithm.PS256).generate();
		env.putObject("server_jwks", JsonParser.parseString(new JWKSet(signingKey).toString(false)).getAsJsonObject());

		JsonObject ssfConfig = new JsonObject();
		JsonObject stream = new JsonObject();
		stream.addProperty("audience", "https://atp.example");
		ssfConfig.add("stream", stream);
		JsonObject config = new JsonObject();
		config.add("ssf", ssfConfig);
		env.putObject("config", config);

		receiver = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		receiver.setHttpsConfigurator(new HttpsConfigurator(selfSignedTlsContext()));
		receiver.createContext("/events", exchange -> {
			receivedSets.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			exchange.sendResponseHeaders(202, -1);
			exchange.close();
		});
		receiver.start();

		transmitter = new SsfTransmitterCapability(host,
			() -> new SsfTransmitterSettings(ISSUER, ISSUER + "/jwks", "https://suite-mtls.example/test-mtls/a/recco",
				RECCoSsfEvents.EVENT_TYPES, "urn:ietf:rfc:8705", "ALL"),
			request -> authorizedPaths.add(request.path()),
			new SsfTransmitterListener() {
				@Override
				public void onStreamCreated(String streamId) {
					createdStreams.add(streamId);
				}

				@Override
				public void onEventAcknowledged(String streamId, OIDSSFSecurityEvent event) {
					acknowledgedJtis.add(event.jti());
				}
			});
		transmitter.configure();

		dispatcher = EndpointDispatcher.builder()
			.endpoints(transmitter)
			.onUnmatched(request -> "unmatched")
			.build();
	}

	@AfterEach
	public void tearDown() {
		receiver.stop(0);
	}

	@Test
	public void publishesTransmitterConfigurationBelowTheIssuerPath() {
		Object response = send(Channel.WELL_KNOWN, "GET", "/.well-known/ssf-configuration/test/a/recco", null);

		JsonObject metadata = ((JsonObject) ((ResponseEntity<?>) response).getBody());
		assertEquals(ISSUER, OIDFJSON.getString(metadata.get("issuer")));
		assertEquals(ISSUER + "/jwks", OIDFJSON.getString(metadata.get("jwks_uri")));
		assertEquals("https://suite-mtls.example/test-mtls/a/recco/ssf/stream", OIDFJSON.getString(metadata.get("configuration_endpoint")));
		assertEquals("urn:ietf:rfc:8705",
			OIDFJSON.getString(metadata.getAsJsonArray("authorization_schemes").get(0).getAsJsonObject().get("spec_urn")));
		assertEquals("ALL", OIDFJSON.getString(metadata.get("default_subjects")));
	}

	@Test
	public void streamVerificationAndGrantRevokedEventReachTheReceiver() throws Exception {
		String streamId = createStream();
		assertEquals(List.of(streamId), createdStreams);
		assertEquals(streamId, transmitter.streamId().orElseThrow());

		JsonObject verification = new JsonObject();
		verification.addProperty("stream_id", streamId);
		verification.addProperty("state", "abc");
		ResponseEntity<?> verifyResponse = (ResponseEntity<?>) send(Channel.MTLS, "POST", SsfTransmitterCapability.VERIFY_PATH, verification);
		assertEquals(204, verifyResponse.getStatusCode().value());

		JsonObject grant = new JsonObject();
		grant.addProperty("format", "opaque");
		grant.addProperty("id", "grant-123");
		String revokedJti = transmitter.sendEvent(streamId, grant, new SsfEvent(RECCoSsfEvents.GRANT_REVOKED_EVENT_TYPE,
			Map.of("event_timestamp", 1796601600L, "revocation_reason", "Consumer no longer wants to share their data"), Set.of()));
		assertNotNull(revokedJti);

		// one delivery task per stream, however many events are queued
		assertEquals(1, backgroundTasks.size());
		backgroundTasks.get(0).call();

		assertEquals(2, receivedSets.size());
		SignedJWT verificationSet = SignedJWT.parse(receivedSets.get(0));
		assertEquals("secevent+jwt", verificationSet.getHeader().getType().getType());
		assertEquals(JWSAlgorithm.PS256, verificationSet.getHeader().getAlgorithm());
		assertEquals("sig-1", verificationSet.getHeader().getKeyID());
		assertTrue(verificationSet.getJWTClaimsSet().getJSONObjectClaim("events").containsKey(SsfEvents.SSF_STREAM_VERIFICATION_EVENT_TYPE));

		SignedJWT revokedSet = SignedJWT.parse(receivedSets.get(1));
		assertEquals(JWSAlgorithm.PS256, revokedSet.getHeader().getAlgorithm());
		assertEquals(ISSUER, revokedSet.getJWTClaimsSet().getIssuer());
		assertEquals(List.of("https://atp.example"), revokedSet.getJWTClaimsSet().getAudience());
		assertEquals(revokedJti, revokedSet.getJWTClaimsSet().getJWTID());
		assertEquals("grant-123", revokedSet.getJWTClaimsSet().getJSONObjectClaim("sub_id").get("id"));
		Map<String, Object> events = revokedSet.getJWTClaimsSet().getJSONObjectClaim("events");
		assertEquals(Set.of(RECCoSsfEvents.GRANT_REVOKED_EVENT_TYPE), events.keySet());

		assertEquals(2, acknowledgedJtis.size());
		assertEquals(revokedJti, acknowledgedJtis.get(1));
		assertEquals(List.of(SsfTransmitterCapability.STREAM_PATH, SsfTransmitterCapability.VERIFY_PATH), authorizedPaths);
		assertEquals(List.of(), failedConditions);
	}

	private static SSLContext selfSignedTlsContext() throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		KeyPair keys = generator.generateKeyPair();
		X500Name name = new X500Name("CN=127.0.0.1");
		Instant now = Instant.now();
		X509Certificate certificate = new JcaX509CertificateConverter().getCertificate(
			new JcaX509v3CertificateBuilder(name, BigInteger.ONE, Date.from(now.minus(1, ChronoUnit.DAYS)),
				Date.from(now.plus(1, ChronoUnit.DAYS)), name, keys.getPublic())
				.build(new JcaContentSignerBuilder("SHA256withRSA").build(keys.getPrivate())));

		KeyStore keyStore = KeyStore.getInstance("PKCS12");
		keyStore.load(null, null);
		keyStore.setKeyEntry("receiver", keys.getPrivate(), new char[0], new Certificate[] {certificate});
		KeyManagerFactory keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
		keyManagers.init(keyStore, new char[0]);
		SSLContext context = SSLContext.getInstance("TLS");
		context.init(keyManagers.getKeyManagers(), null, null);
		return context;
	}

	private String createStream() {
		JsonObject delivery = new JsonObject();
		delivery.addProperty("method", "urn:ietf:rfc:8935");
		delivery.addProperty("endpoint_url", "https://127.0.0.1:" + receiver.getAddress().getPort() + "/events");
		JsonArray eventsRequested = new JsonArray();
		eventsRequested.add(RECCoSsfEvents.GRANT_REVOKED_EVENT_TYPE);
		JsonObject streamRequest = new JsonObject();
		streamRequest.add("delivery", delivery);
		streamRequest.add("events_requested", eventsRequested);

		ResponseEntity<?> response = (ResponseEntity<?>) send(Channel.MTLS, "POST", SsfTransmitterCapability.STREAM_PATH, streamRequest);
		assertEquals(201, response.getStatusCode().value());
		return OIDFJSON.getString(((JsonObject) response.getBody()).get("stream_id"));
	}

	private Object send(Channel channel, String method, String path, JsonObject body) {
		JsonObject requestParts = new JsonObject();
		requestParts.addProperty("method", method);
		requestParts.add("headers", new JsonObject());
		requestParts.add("query_string_params", new JsonObject());
		if (body != null) {
			requestParts.addProperty("body", body.toString());
			requestParts.add("body_json", body);
		}
		String requestId = "incoming_request_" + System.nanoTime();
		env.putObject(requestId, requestParts);
		return dispatcher.dispatch(EndpointRequest.of(channel, path, null, null, null, requestParts).withRequestId(requestId));
	}
}
