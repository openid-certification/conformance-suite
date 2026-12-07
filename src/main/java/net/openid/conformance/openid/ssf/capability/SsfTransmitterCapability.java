package net.openid.conformance.openid.ssf.capability;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.client.EnsureHttpStatusCodeIsAnyOf;
import net.openid.conformance.condition.client.WaitForOneSecond;
import net.openid.conformance.openid.ssf.SsfConstants;
import net.openid.conformance.openid.ssf.SsfEvent;
import net.openid.conformance.openid.ssf.SsfEvents;
import net.openid.conformance.openid.ssf.conditions.events.OIDSSFEnsurePushDeliveryResponseBodyIsEmpty;
import net.openid.conformance.openid.ssf.conditions.events.OIDSSFSecurityEvent;
import net.openid.conformance.openid.ssf.conditions.streams.OIDSSFEnsurePushDeliveryEndpointUrlIsHttps;
import net.openid.conformance.openid.ssf.conditions.streams.OIDSSFEnsureStreamDeliveryMethodMatchesVariant;
import net.openid.conformance.openid.ssf.conditions.streams.OIDSSFGenerateStreamSET;
import net.openid.conformance.openid.ssf.conditions.streams.OIDSSFGenerateStreamVerificationSET;
import net.openid.conformance.openid.ssf.conditions.streams.OIDSSFHandlePushDeliveryToReceiver;
import net.openid.conformance.openid.ssf.conditions.streams.OIDSSFHandleStreamCreateRequest;
import net.openid.conformance.openid.ssf.conditions.streams.OIDSSFHandleStreamCreateRequestValidation;
import net.openid.conformance.openid.ssf.conditions.streams.OIDSSFHandleStreamDeleteRequest;
import net.openid.conformance.openid.ssf.conditions.streams.OIDSSFHandleStreamLookupRequest;
import net.openid.conformance.openid.ssf.conditions.streams.OIDSSFHandleStreamRequestBodyParsing;
import net.openid.conformance.openid.ssf.conditions.streams.OIDSSFHandleStreamStatusLookup;
import net.openid.conformance.openid.ssf.conditions.streams.OIDSSFHandleStreamVerificationRequest;
import net.openid.conformance.openid.ssf.conditions.streams.OIDSSFStreamUtils;
import net.openid.conformance.openid.ssf.conditions.streams.OIDSSFWarnTransmitterSuppliedPropertiesInStreamCreateRequest;
import net.openid.conformance.openid.ssf.eventstore.OIDSSFEventStore;
import net.openid.conformance.openid.ssf.eventstore.OIDSSFInMemoryEventStore;
import net.openid.conformance.openid.ssf.variant.SsfDeliveryMode;
import net.openid.conformance.testmodule.Command;
import net.openid.conformance.testmodule.OIDFJSON;
import net.openid.conformance.testmodule.capability.CapabilityHost;
import net.openid.conformance.testmodule.endpoint.Channel;
import net.openid.conformance.testmodule.endpoint.Endpoint;
import net.openid.conformance.testmodule.endpoint.EndpointRequest;
import net.openid.conformance.testmodule.endpoint.WellKnown;
import net.openid.conformance.util.OAuthUriUtil;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static net.openid.conformance.testmodule.ConditionCallBuilder.continueOnFailure;
import static net.openid.conformance.testmodule.ConditionCallBuilder.stopOnFailure;
import static net.openid.conformance.testmodule.ConditionCallBuilder.warnOnFailure;

/**
 * An emulated SSF transmitter with push delivery (RFC 8935) that a test module mounts next to
 * whatever else it emulates. It owns the transmitter configuration document, the stream, status
 * and verification endpoints, the queue of SETs and their delivery.
 *
 * <p>The host mounts it by returning it from its endpoint handlers, calls {@link #configure()}
 * once its issuer and signing keys are in the environment, and asks it to send events with
 * {@link #sendEvent}. SETs are signed with the host's {@code server_jwks}, so a host that also
 * emulates an authorization server presents one issuer with one key set.
 *
 * <p>SPIKE: covers stream creation, lookup, deletion, status lookup, verification and push
 * delivery. Stream updates, status changes, poll delivery and subject management stay in
 * {@code AbstractOIDSSFReceiverTestModule}.
 */
public class SsfTransmitterCapability {

	public static final String STREAM_PATH = "ssf/stream";
	public static final String STATUS_PATH = "ssf/status";
	public static final String VERIFY_PATH = "ssf/verify";

	protected final CapabilityHost host;
	protected final Supplier<SsfTransmitterSettings> settingsSupplier;
	protected final Consumer<EndpointRequest> authorizer;
	protected final SsfTransmitterListener listener;
	protected final OIDSSFEventStore eventStore = new OIDSSFInMemoryEventStore();

	/** Streams with a delivery task scheduled or running, so that only one runs per stream. */
	protected final Set<String> pushDeliveryActive = ConcurrentHashMap.newKeySet();

	/**
	 * @param settingsSupplier read in {@link #configure()}, when the host knows its issuer
	 * @param authorizer decides whether a stream management request may proceed; it throws to
	 *                   refuse. The host supplies it because how a receiver is authorized (bearer
	 *                   token, client certificate) is the host's contract, not the transmitter's
	 */
	public SsfTransmitterCapability(CapabilityHost host, Supplier<SsfTransmitterSettings> settingsSupplier,
			Consumer<EndpointRequest> authorizer, SsfTransmitterListener listener) {
		this.host = host;
		this.settingsSupplier = settingsSupplier;
		this.authorizer = authorizer;
		this.listener = listener;
	}

	/**
	 * Publishes the transmitter's state into the {@code ssf} environment object, where the SSF
	 * conditions expect it.
	 */
	public void configure() {
		SsfTransmitterSettings settings = settingsSupplier.get();

		host.env().putString("ssf", "issuer", settings.issuer());
		host.env().putString("ssf", "configuration_url",
			OAuthUriUtil.generateWellKnownUrlForPath(settings.issuer(), "ssf-configuration"));
		host.exposeEnvString("ssf_configuration_url", "ssf", "configuration_url");

		List<String> eventsSupported = new ArrayList<>(SsfEvents.SSF_EVENT_TYPES);
		eventsSupported.addAll(settings.eventsSupported());
		JsonObject defaultConfig = new JsonObject();
		defaultConfig.add("events_supported", OIDFJSON.convertListToJsonArray(eventsSupported));
		defaultConfig.addProperty("supports_multiple_streams_per_receiver", false);
		host.env().putObject("ssf", "default_config", defaultConfig);

		List<String> deliveryMethods = List.of(SsfConstants.DELIVERY_METHOD_PUSH_RFC_8935_URI);
		host.env().putArray("ssf", "delivery_methods_supported", OIDFJSON.convertListToJsonArray(deliveryMethods));

		JsonObject metadata = new JsonObject();
		metadata.addProperty("issuer", settings.issuer());
		metadata.addProperty("spec_version", "1_0");
		metadata.addProperty("jwks_uri", settings.jwksUri());
		metadata.add("delivery_methods_supported", OIDFJSON.convertListToJsonArray(deliveryMethods));
		metadata.addProperty("configuration_endpoint", settings.endpointBaseUrl() + "/" + STREAM_PATH);
		metadata.addProperty("status_endpoint", settings.endpointBaseUrl() + "/" + STATUS_PATH);
		metadata.addProperty("verification_endpoint", settings.endpointBaseUrl() + "/" + VERIFY_PATH);
		JsonObject authorizationScheme = new JsonObject();
		authorizationScheme.addProperty("spec_urn", settings.authorizationSchemeUrn());
		metadata.add("authorization_schemes", OIDFJSON.convertJsonObjectListToJsonArray(List.of(authorizationScheme)));
		if (settings.defaultSubjects() != null) {
			metadata.addProperty("default_subjects", settings.defaultSubjects());
		}
		host.env().putObject("ssf", "transmitter_metadata", metadata);
	}

	// --- endpoints ---

	@WellKnown(value = "ssf-configuration", methods = "GET")
	public Object transmitterConfiguration() {
		return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
			.body(host.env().getElementFromObject("ssf", "transmitter_metadata"));
	}

	@Endpoint(path = STREAM_PATH, channels = {Channel.HTTP, Channel.MTLS})
	public Object stream(EndpointRequest request) {
		return handle("SSF stream configuration endpoint", request, () -> switch (request.method()) {
			case "POST" -> createStream();
			case "GET" -> {
				host.call(continueOnFailure(OIDSSFHandleStreamLookupRequest.class).requirements("OIDSSF-8.1.1.2"));
				yield streamOperationResponse();
			}
			case "DELETE" -> deleteStream();
			default -> host.unexpectedRequest(request.path(), request.requestParts());
		});
	}

	@Endpoint(path = STATUS_PATH, methods = "GET", channels = {Channel.HTTP, Channel.MTLS})
	public Object status(EndpointRequest request) {
		return handle("SSF stream status endpoint", request, () -> {
			host.call(continueOnFailure(OIDSSFHandleStreamStatusLookup.class).requirements("OIDSSF-8.1.2.1"));
			return streamOperationResponse();
		});
	}

	@Endpoint(path = VERIFY_PATH, methods = "POST", channels = {Channel.HTTP, Channel.MTLS})
	public Object verify(EndpointRequest request) {
		return handle("SSF stream verification endpoint", request, () -> {
			host.call(continueOnFailure(OIDSSFHandleStreamVerificationRequest.class).requirements("OIDSSF-8.1.4.2"));
			JsonObject result = streamOperationResult();
			if (isSuccess(result)) {
				String streamId = host.env().getString("incoming_request", "body_json.stream_id");
				host.call(stopOnFailure(new OIDSSFGenerateStreamVerificationSET(eventStore)).requirements("OIDSSF-8.1.4.2"));
				schedulePushDelivery(streamId);
			}
			return streamOperationResponse();
		});
	}

	// --- actions for the host ---

	/** The id of the receiver's stream, if it has created one. */
	public Optional<String> streamId() {
		JsonElement streams = host.env().getElementFromObject("ssf", "streams");
		if (streams == null || !streams.isJsonObject()) {
			return Optional.empty();
		}
		return streams.getAsJsonObject().keySet().stream().findFirst();
	}

	/**
	 * Signs a SET for {@code event} about {@code subject}, queues it on the stream and starts
	 * delivery. Must be called while the test lock is held. Returns the {@code jti} of the SET.
	 */
	public String sendEvent(String streamId, JsonObject subject, SsfEvent event) {
		String[] jti = new String[1];
		host.call(stopOnFailure(new OIDSSFGenerateStreamSET(eventStore, streamId, subject, event,
			(sid, setJti) -> jti[0] = setJti)).requirements("OIDSSF-4.1"));
		schedulePushDelivery(streamId);
		return jti[0];
	}

	// --- internals ---

	protected Object handle(String blockName, EndpointRequest request, Supplier<Object> handler) {
		return host.whileRunning(() -> {
			host.call(new Command().startBlock(blockName).mapKey("incoming_request", request.requestId()));
			try {
				authorizer.accept(request);
				return handler.get();
			} finally {
				host.call(new Command().unmapKey("incoming_request").endBlock());
			}
		});
	}

	protected Object createStream() {
		host.call(continueOnFailure(OIDSSFHandleStreamRequestBodyParsing.class).requirements("OIDSSF-8.1.1.1"));
		host.call(continueOnFailure(OIDSSFHandleStreamCreateRequestValidation.class).requirements("OIDSSF-8.1.1.1"));
		host.call(continueOnFailure(OIDSSFEnsurePushDeliveryEndpointUrlIsHttps.class).requirements("RFC8935-5.3"));
		host.call(warnOnFailure(OIDSSFWarnTransmitterSuppliedPropertiesInStreamCreateRequest.class).requirements("OIDSSF-8.1.1.1"));
		host.call(continueOnFailure(OIDSSFHandleStreamCreateRequest.class).requirements("OIDSSF-8.1.1.1"));

		JsonObject result = streamOperationResult();
		String streamId = OIDFJSON.tryGetString(result.get("stream_id"));
		if (result.get("error") == null && streamId != null) {
			host.call(continueOnFailure(new OIDSSFEnsureStreamDeliveryMethodMatchesVariant(streamId, SsfDeliveryMode.PUSH))
				.requirements("OIDSSF-6.1.1"));
			listener.onStreamCreated(streamId);
		}
		return streamOperationResponse();
	}

	protected Object deleteStream() {
		host.call(continueOnFailure(new OIDSSFHandleStreamDeleteRequest(eventStore)).requirements("OIDSSF-8.1.1.5"));
		JsonObject result = streamOperationResult();
		String streamId = OIDFJSON.tryGetString(result.get("stream_id"));
		if (result.get("error") == null && streamId != null) {
			listener.onStreamDeleted(streamId);
		}
		return ResponseEntity.status(OIDFJSON.getInt(result.get("status_code"))).build();
	}

	protected JsonObject streamOperationResult() {
		return host.env().getElementFromObject("ssf", "stream_op_result").getAsJsonObject();
	}

	protected boolean isSuccess(JsonObject result) {
		int statusCode = OIDFJSON.getInt(result.get("status_code"));
		return statusCode >= 200 && statusCode < 300;
	}

	protected Object streamOperationResponse() {
		JsonObject result = streamOperationResult();
		int statusCode = OIDFJSON.getInt(result.get("status_code"));
		JsonElement body = result.get("result");
		if (result.has("error") || body == null) {
			return ResponseEntity.status(statusCode).build();
		}
		return ResponseEntity.status(statusCode).contentType(MediaType.APPLICATION_JSON).body(body);
	}

	protected void schedulePushDelivery(String streamId) {
		if (!pushDeliveryActive.add(streamId)) {
			return;
		}
		host.runInBackground(() -> {
			try {
				deliverQueuedEvents(streamId);
			} finally {
				pushDeliveryActive.remove(streamId);
			}
			return "done";
		}, 1, TimeUnit.SECONDS);
	}

	protected void deliverQueuedEvents(String streamId) {
		while (!host.isTestOver()) {
			JsonObject streamConfig = OIDSSFStreamUtils.getStreamConfig(host.env(), streamId);
			if (streamConfig == null) {
				return;
			}
			OIDSSFEventStore.EventsBatch batch = eventStore.pollEvents(streamId, 1);
			if (batch == null || batch.events().isEmpty()) {
				return;
			}
			OIDSSFSecurityEvent event = batch.events().get(0);

			host.call(new Command().startBlock("Push " + event.type() + " to the receiver"));
			host.call(warnOnFailure(new OIDSSFHandlePushDeliveryToReceiver(streamId, event,
				listener::onEventAcknowledged, listener::onEventNotAcknowledged)).requirements("OIDSSF-6.1.1"));
			host.call(continueOnFailure(new EnsureHttpStatusCodeIsAnyOf(202)).requirements("RFC8935-2.2"));
			Integer pushStatus = host.env().getInteger("endpoint_response", "status");
			if (pushStatus != null && pushStatus >= 200 && pushStatus < 300) {
				host.call(continueOnFailure(OIDSSFEnsurePushDeliveryResponseBodyIsEmpty.class).requirements("RFC8935-2.2"));
			}
			host.call(new Command().endBlock());

			if (eventStore.hasEventsForStream(streamId)) {
				host.call(warnOnFailure(WaitForOneSecond.class));
			}
		}
	}
}
