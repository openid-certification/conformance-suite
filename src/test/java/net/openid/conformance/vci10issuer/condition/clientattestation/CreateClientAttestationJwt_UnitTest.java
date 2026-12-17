package net.openid.conformance.vci10issuer.condition.clientattestation;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.openid.conformance.condition.Condition;
import net.openid.conformance.condition.ConditionError;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.testmodule.Environment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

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
	public void failsWhenAttesterJwksIsMissing() {
		putClientAttestationConfig(new JsonObject());

		ConditionError e = assertThrows(ConditionError.class, () -> cond.execute(env));
		assertTrue(e.getMessage().contains("'Client Attester Keys JWKS' field is missing"));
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
