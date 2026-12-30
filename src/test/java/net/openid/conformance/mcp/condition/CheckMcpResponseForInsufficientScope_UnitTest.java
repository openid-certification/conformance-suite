package net.openid.conformance.mcp.condition;

import net.openid.conformance.condition.Condition.ConditionResult;
import net.openid.conformance.condition.ConditionError;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
public class CheckMcpResponseForInsufficientScope_UnitTest {

	// verbatim from an interop partner's server, 2026-12-29
	private static final String CHALLENGE = "Bearer resource_metadata=\\\"https://rs.example/.well-known/oauth-protected-resource/mcp\\\", "
		+ "scope=\\\"mcp:tools\\\", error=\\\"insufficient_scope\\\", error_description=\\\"the token's scopes do not include 'mcp:tools', which this request requires.\\\"";

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private CheckMcpResponseForInsufficientScope cond;

	@BeforeEach
	public void setUp() {
		cond = new CheckMcpResponseForInsufficientScope();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putString("mcp_requested_scope", "mcp:read");
	}

	private void response(int status, String wwwAuthenticate) {
		String headers = wwwAuthenticate == null ? "{}" : "{\"www-authenticate\": \"" + wwwAuthenticate + "\"}";
		env.putObject(CallMcpEndpoint.RESPONSE_KEY, McpTestData.json("{\"status\": " + status + ", \"headers\": " + headers + ", \"body\": \"{}\"}"));
	}

	@Test
	public void forbiddenWithInsufficientScopeChallengeSetsStepUp() {
		response(403, CHALLENGE);
		assertDoesNotThrow(() -> cond.execute(env));
		assertThat(env.getBoolean(CheckMcpResponseForInsufficientScope.FLAG)).isTrue();
		assertThat(env.getString(CheckMcpResponseForInsufficientScope.SCOPE)).isEqualTo("mcp:tools");
		assertThat(OIDFJSON.getString(env.getObject(CheckMcpResponseForInsufficientScope.CHALLENGE).getAsJsonObject("params").get("error"))).isEqualTo("insufficient_scope");
	}

	@Test
	public void multiScopeChallengeIsKeptWhole() {
		response(403, "Bearer error=\\\"insufficient_scope\\\", scope=\\\"files:read files:write user:profile\\\"");
		assertDoesNotThrow(() -> cond.execute(env));
		assertThat(env.getString(CheckMcpResponseForInsufficientScope.SCOPE)).isEqualTo("files:read files:write user:profile");
	}

	@Test
	public void successDoesNotSetStepUp() {
		response(200, null);
		assertDoesNotThrow(() -> cond.execute(env));
		assertThat(env.getBoolean(CheckMcpResponseForInsufficientScope.FLAG)).isFalse();
		assertThat(env.getString(CheckMcpResponseForInsufficientScope.SCOPE)).isNull();
	}

	@Test
	public void plainForbiddenWithoutChallengeDoesNotSetStepUp() {
		// not a scope problem the client can fix; left to the normal response validation
		response(403, null);
		assertDoesNotThrow(() -> cond.execute(env));
		assertThat(env.getBoolean(CheckMcpResponseForInsufficientScope.FLAG)).isFalse();
	}

	@Test
	public void unauthorizedInvalidTokenChallengeDoesNotSetStepUp() {
		response(401, "Bearer error=\\\"invalid_token\\\", resource_metadata=\\\"https://rs.example/.well-known/oauth-protected-resource\\\"");
		assertDoesNotThrow(() -> cond.execute(env));
		assertThat(env.getBoolean(CheckMcpResponseForInsufficientScope.FLAG)).isFalse();
	}

	@Test
	public void insufficientScopeOnWrongStatusFails() {
		response(401, CHALLENGE);
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void insufficientScopeWithoutScopeParameterFails() {
		response(403, "Bearer error=\\\"insufficient_scope\\\", resource_metadata=\\\"https://rs.example/.well-known/oauth-protected-resource\\\"");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void previousStepUpStateIsClearedOnSuccess() {
		response(403, CHALLENGE);
		cond.execute(env);
		response(200, null);
		cond.execute(env);
		assertThat(env.getBoolean(CheckMcpResponseForInsufficientScope.FLAG)).isFalse();
		assertThat(env.getString(CheckMcpResponseForInsufficientScope.SCOPE)).isNull();
		assertThat(env.containsObject(CheckMcpResponseForInsufficientScope.CHALLENGE)).isFalse();
	}
}
