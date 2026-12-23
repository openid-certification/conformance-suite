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
public class EnsureMcpTokenRequestContainsResource_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private EnsureMcpTokenRequestContainsResource cond;

	@BeforeEach
	public void setUp() {
		cond = new EnsureMcpTokenRequestContainsResource();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putString("mcp_endpoint_url", McpTestData.MCP_ENDPOINT);
	}

	@Test
	public void matchingResourcePasses() {
		env.putObject("token_endpoint_request", McpTestData.json("{\"body_form_params\": {\"grant_type\": \"authorization_code\", \"resource\": \"" + McpTestData.MCP_ENDPOINT + "\"}}"));
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void missingResourceFails() {
		env.putObject("token_endpoint_request", McpTestData.json("{\"body_form_params\": {\"grant_type\": \"authorization_code\"}}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void emptyResourceFails() {
		env.putObject("token_endpoint_request", McpTestData.json("{\"body_form_params\": {\"resource\": \"\"}}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
