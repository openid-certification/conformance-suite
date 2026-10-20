package net.openid.conformance.vci10issuer.condition;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.openid.conformance.condition.Condition;
import net.openid.conformance.condition.ConditionError;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;
import net.openid.conformance.util.TestKeysAndCerts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
@ExtendWith(MockitoExtension.class)
public class VCICheckKeyAttestationJwksIfKeyAttestationIsRequired_UnitTest {

	private static final String JWKS = "{\"keys\":[{\"kty\":\"EC\",\"crv\":\"P-256\",\"kid\":\"key-attester\"}]}";

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private VCICheckKeyAttestationJwksIfKeyAttestationIsRequired cond;

	@BeforeEach
	public void setUp() {
		cond = new VCICheckKeyAttestationJwksIfKeyAttestationIsRequired();
		cond.setProperties("UNIT-TEST", eventLog, Condition.ConditionResult.INFO);
		env.putObject("config", new JsonObject());
	}

	private void requireKeyAttestation() {
		env.putBoolean("vci_requires_cryptographic_binding", true);
		env.putString("vci_proof_type_key", "jwt");
		env.putObject("vci_proof_type", JsonParser.parseString("{\"key_attestations_required\":{}}").getAsJsonObject());
	}

	private void putConfig(String json) {
		env.putObject("config", JsonParser.parseString(json).getAsJsonObject());
	}

	@Test
	public void skipsWhenKeyAttestationIsNotRequired() {
		env.putBoolean("vci_requires_cryptographic_binding", true);
		env.putString("vci_proof_type_key", "jwt");
		env.putObject("vci_proof_type", new JsonObject());

		assertDoesNotThrow(() -> cond.execute(env));
		assertNull(env.getObject("vci_key_attestation_jwks"));
	}

	@Test
	public void acceptsJwksObject() {
		requireKeyAttestation();
		putConfig("{\"client_attestation\":{\"key_attestation_jwks\":" + JWKS + "}}");

		assertDoesNotThrow(() -> cond.execute(env));
		assertEquals(JsonParser.parseString(JWKS), env.getObject("vci_key_attestation_jwks"));
	}

	@Test
	public void acceptsJwksObjectUnderLegacyKey() {
		requireKeyAttestation();
		putConfig("{\"vci\":{\"key_attestation_jwks\":" + JWKS + "}}");

		assertDoesNotThrow(() -> cond.execute(env));
		assertEquals(JsonParser.parseString(JWKS), env.getObject("vci_key_attestation_jwks"));
	}

	@Test
	public void fallsBackToTheBuiltInWalletProviderCertificateWhenNoneIsConfigured() {
		requireKeyAttestation();

		assertDoesNotThrow(() -> cond.execute(env));

		JsonObject jwks = env.getObject("vci_key_attestation_jwks");
		assertEquals(1, jwks.getAsJsonArray("keys").size());
		assertEquals(TestKeysAndCerts.getWalletAttestationSigner().getJwk().getX509CertChain().get(0).toString(),
			OIDFJSON.getString(jwks.getAsJsonArray("keys").get(0).getAsJsonObject().get("x5c").getAsJsonArray().get(0)));
	}

	@Test
	public void failsWhenJwksIsConfiguredAsText() {
		requireKeyAttestation();
		JsonObject clientAttestation = new JsonObject();
		clientAttestation.addProperty("key_attestation_jwks", JWKS);
		JsonObject config = new JsonObject();
		config.add("client_attestation", clientAttestation);
		env.putObject("config", config);

		ConditionError e = assertThrows(ConditionError.class, () -> cond.execute(env));
		assertTrue(e.getMessage().contains("must be a JSON object"));
	}
}
