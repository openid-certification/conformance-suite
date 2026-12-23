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

/**
 * Covers {@link AddResourceToAuthorizationEndpointRequest} and {@link AddResourceToTokenEndpointRequest}.
 */
@ExtendWith(MockitoExtension.class)
public class AddResourceToRequests_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	@Test
	public void authorizationRequestGetsResource() {
		AddResourceToAuthorizationEndpointRequest cond = new AddResourceToAuthorizationEndpointRequest();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putString("mcp_endpoint_url", McpTestData.MCP_ENDPOINT);
		env.putObject("authorization_endpoint_request", McpTestData.json("{\"client_id\": \"test-client-id\"}"));
		cond.execute(env);
		assertThat(env.getString("authorization_endpoint_request", "resource")).isEqualTo(McpTestData.MCP_ENDPOINT);
		assertThat(env.getString("authorization_endpoint_request", "client_id")).isEqualTo("test-client-id");
	}

	@Test
	public void authorizationRequestWithoutEndpointUrlFails() {
		AddResourceToAuthorizationEndpointRequest cond = new AddResourceToAuthorizationEndpointRequest();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putObject("authorization_endpoint_request", new JsonObject());
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void tokenRequestGetsResource() {
		AddResourceToTokenEndpointRequest cond = new AddResourceToTokenEndpointRequest();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putString("mcp_endpoint_url", McpTestData.MCP_ENDPOINT);
		env.putObject("token_endpoint_request_form_parameters", McpTestData.json("{\"grant_type\": \"authorization_code\"}"));
		cond.execute(env);
		assertThat(env.getString("token_endpoint_request_form_parameters", "resource")).isEqualTo(McpTestData.MCP_ENDPOINT);
	}

	@Test
	public void tokenRequestWithoutFormFails() {
		AddResourceToTokenEndpointRequest cond = new AddResourceToTokenEndpointRequest();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putString("mcp_endpoint_url", McpTestData.MCP_ENDPOINT);
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
