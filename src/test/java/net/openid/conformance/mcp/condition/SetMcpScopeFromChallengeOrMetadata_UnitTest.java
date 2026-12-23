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
public class SetMcpScopeFromChallengeOrMetadata_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private SetMcpScopeFromChallengeOrMetadata cond;

	@BeforeEach
	public void setUp() {
		cond = new SetMcpScopeFromChallengeOrMetadata();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putObject("authorization_endpoint_request", McpTestData.json("{\"client_id\": \"test-client-id\", \"scope\": \"openid\"}"));
	}

	@Test
	public void challengeScopeWins() {
		env.putObject(ExtractMcpWwwAuthenticateChallenge.KEY, McpTestData.json("{\"scheme\": \"Bearer\", \"params\": {\"scope\": \"mcp:tools\"}}"));
		env.putObject("oauth_protected_resource_metadata", McpTestData.json("{\"scopes_supported\": [\"a\", \"b\"]}"));
		cond.execute(env);
		assertThat(env.getString("authorization_endpoint_request", "scope")).isEqualTo("mcp:tools");
		assertThat(env.getString("mcp_requested_scope")).isEqualTo("mcp:tools");
	}

	@Test
	public void scopesSupportedAreJoinedWhenNoChallengeScope() {
		env.putObject(ExtractMcpWwwAuthenticateChallenge.KEY, McpTestData.json("{\"scheme\": \"Bearer\", \"params\": {}}"));
		env.putObject("oauth_protected_resource_metadata", McpTestData.json("{\"scopes_supported\": [\"mcp:tools\", \"mcp:tools:write\"]}"));
		cond.execute(env);
		assertThat(env.getString("authorization_endpoint_request", "scope")).isEqualTo("mcp:tools mcp:tools:write");
	}

	@Test
	public void scopeIsOmittedWhenNothingAvailable() {
		env.putObject(ExtractMcpWwwAuthenticateChallenge.KEY, new JsonObject());
		env.putObject("oauth_protected_resource_metadata", McpTestData.json("{\"resource\": \"x\"}"));
		cond.execute(env);
		assertThat(env.getObject("authorization_endpoint_request").has("scope")).isFalse();
		assertThat(env.getString("mcp_requested_scope")).isNull();
	}

	@Test
	public void nonStringScopesSupportedFails() {
		env.putObject(ExtractMcpWwwAuthenticateChallenge.KEY, new JsonObject());
		env.putObject("oauth_protected_resource_metadata", McpTestData.json("{\"scopes_supported\": [1]}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
