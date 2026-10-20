package net.openid.conformance.vci10issuer.condition.clientattestation;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.SignedJWT;
import net.openid.conformance.condition.Condition;
import net.openid.conformance.condition.ConditionError;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.util.TestKeysAndCerts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
@ExtendWith(MockitoExtension.class)
public class CreateClientAttestationJwt_UnitTest {

	private static final String JWKS = "{\"keys\":[{\"kty\":\"EC\",\"crv\":\"P-256\",\"kid\":\"client-attester\"}]}";

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private CreateClientAttestationJwt cond;

	@BeforeEach
	public void setUp() {
		cond = new CreateClientAttestationJwt();
		cond.setProperties("UNIT-TEST", eventLog, Condition.ConditionResult.INFO);
		env.putObject("vci", new JsonObject());
		env.putObject("client", JsonParser.parseString("{\"client_id\":\"wallet-1\"}").getAsJsonObject());
	}

	private void putClientAttestationConfig(JsonObject clientAttestation) {
		clientAttestation.addProperty("issuer", "https://wallet-provider.example.com");
		JsonObject config = new JsonObject();
		config.add("client_attestation", clientAttestation);
		env.putObject("config", config);
	}

	@Test
	public void signsWithTheBuiltInWalletProviderCertificateWhenAttesterJwksIsMissing() throws Exception {
		putClientAttestationConfig(new JsonObject());
		env.putString("client", "client_instance_key_public",
			new ECKeyGenerator(Curve.P_256).generate().toPublicJWK().toJSONString());

		assertDoesNotThrow(() -> cond.execute(env));

		SignedJWT attestation = SignedJWT.parse(env.getString("client", "client_attestation"));
		assertEquals(TestKeysAndCerts.getWalletAttestationSigner().getJwk().getX509CertChain().get(0).toString(),
			attestation.getHeader().getX509CertChain().get(0).toString());
	}

	@Test
	public void failsWhenAttesterJwksIsConfiguredAsText() {
		JsonObject clientAttestation = new JsonObject();
		clientAttestation.addProperty("attester_jwks", JWKS);
		putClientAttestationConfig(clientAttestation);

		ConditionError e = assertThrows(ConditionError.class, () -> cond.execute(env));
		assertTrue(e.getMessage().contains("must be a JSON object"));
	}
}
