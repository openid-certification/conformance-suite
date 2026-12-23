package net.openid.conformance.mcp.condition;

import com.google.gson.JsonObject;
import net.openid.conformance.condition.Condition.ConditionResult;
import net.openid.conformance.condition.ConditionError;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.testmodule.Environment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
public class ValidateMcpAuthorizationResponseIss_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private ValidateMcpAuthorizationResponseIss cond;

	@BeforeEach
	public void setUp() {
		cond = new ValidateMcpAuthorizationResponseIss();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putString("mcp_authorization_server_issuer", McpTestData.ISSUER);
	}

	private void server(Boolean supported) {
		JsonObject server = new JsonObject();
		server.addProperty("issuer", McpTestData.ISSUER);
		if (supported != null) {
			server.addProperty("authorization_response_iss_parameter_supported", supported);
		}
		env.putObject("server", server);
	}

	private void response(String json) {
		env.putObject("authorization_endpoint_response", McpTestData.json(json));
	}

	@Test
	public void matchingIssPasses() {
		server(true);
		response("{\"code\": \"test-code\", \"state\": \"s\", \"iss\": \"" + McpTestData.ISSUER + "\"}");
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void absentIssWithoutSupportAdvertisedPasses() {
		server(null);
		response("{\"code\": \"test-code\", \"state\": \"s\"}");
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void absentIssWithSupportAdvertisedFails() {
		server(true);
		response("{\"code\": \"test-code\", \"state\": \"s\"}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void differentIssFails() {
		server(false);
		response("{\"code\": \"test-code\", \"iss\": \"https://attacker.test.example\"}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void issWithTrailingSlashFailsSimpleStringComparison() {
		server(true);
		response("{\"code\": \"test-code\", \"iss\": \"" + McpTestData.ISSUER + "/\"}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
