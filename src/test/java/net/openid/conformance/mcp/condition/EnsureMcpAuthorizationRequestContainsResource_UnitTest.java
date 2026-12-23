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

import net.openid.conformance.condition.as.CreateEffectiveAuthorizationRequestParameters;

@ExtendWith(MockitoExtension.class)
public class EnsureMcpAuthorizationRequestContainsResource_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private EnsureMcpAuthorizationRequestContainsResource cond;

	@BeforeEach
	public void setUp() {
		cond = new EnsureMcpAuthorizationRequestContainsResource();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putString("mcp_endpoint_url", McpTestData.MCP_ENDPOINT);
	}

	private void resource(String json) {
		env.putObject(CreateEffectiveAuthorizationRequestParameters.ENV_KEY, McpTestData.json(json));
	}

	@Test
	public void exactMatchPasses() {
		resource("{\"resource\": \"" + McpTestData.MCP_ENDPOINT + "\"}");
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void singleElementArrayPasses() {
		resource("{\"resource\": [\"" + McpTestData.MCP_ENDPOINT + "\"]}");
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void upperCaseHostAndTrailingSlashPass() {
		resource("{\"resource\": \"HTTPS://SUITE.test.example:8443/test/a/mcp-test/mcp/\"}");
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void missingResourceFails() {
		resource("{\"scope\": \"mcp:tools\"}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void otherServerFails() {
		resource("{\"resource\": \"https://other.test.example/mcp\"}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void differentPathFails() {
		resource("{\"resource\": \"" + McpTestData.BASE_URL + "\"}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void fragmentFails() {
		resource("{\"resource\": \"" + McpTestData.MCP_ENDPOINT + "#frag\"}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void relativeUriFails() {
		resource("{\"resource\": \"/test/a/mcp-test/mcp\"}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void multipleResourcesFail() {
		resource("{\"resource\": [\"" + McpTestData.MCP_ENDPOINT + "\", \"https://other.test.example/\"]}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
