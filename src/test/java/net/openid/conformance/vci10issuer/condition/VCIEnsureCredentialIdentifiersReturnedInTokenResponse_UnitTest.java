package net.openid.conformance.vci10issuer.condition;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.Condition;
import net.openid.conformance.condition.ConditionError;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.testmodule.Environment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
public class VCIEnsureCredentialIdentifiersReturnedInTokenResponse_UnitTest {

	private static final String CONFIG_ID = "oid4vc_natural_person_sd";

	private VCIEnsureCredentialIdentifiersReturnedInTokenResponse cond;

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private Environment env;

	@BeforeEach
	public void setUp() {
		cond = new VCIEnsureCredentialIdentifiersReturnedInTokenResponse();
		cond.setProperties("UNIT-TEST", eventLog, Condition.ConditionResult.FAILURE);
		env = new Environment();
		env.putObject("client", new JsonObject());
		env.putObject("token_endpoint_response", new JsonObject());
		env.putString("vci_credential_configuration_id", CONFIG_ID);
	}

	private void givenStoredIdentifiers(String configId, String... identifiers) {
		JsonObject byConfigId = new JsonObject();
		JsonArray arr = new JsonArray();
		for (String id : identifiers) {
			arr.add(id);
		}
		byConfigId.add(configId, arr);
		env.getObject("client").add(
			VCIExtractCredentialIdentifiersFromTokenEndpointResponse.CLIENT_ENV_KEY, byConfigId);
	}

	@Test
	public void testEvaluate_passes_whenIdentifiersStoredForConfigId() {
		givenStoredIdentifiers(CONFIG_ID, "oid4vc_natural_person_sd_0000");

		cond.execute(env);
	}

	@Test
	public void testEvaluate_fails_whenNothingStored() {
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void testEvaluate_fails_whenIdentifiersStoredOnlyForAnotherConfigId() {
		givenStoredIdentifiers("some_other_config", "some_other_config_0000");

		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void testEvaluate_fails_whenStoredIdentifiersListIsEmpty() {
		givenStoredIdentifiers(CONFIG_ID);

		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
