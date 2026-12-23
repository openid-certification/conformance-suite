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
public class EnsureMcpAuthorizationRequestContainsS256CodeChallenge_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private EnsureMcpAuthorizationRequestContainsS256CodeChallenge cond;

	// 43 base64url characters, fabricated for the test
	private static final String CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";

	@BeforeEach
	public void setUp() {
		cond = new EnsureMcpAuthorizationRequestContainsS256CodeChallenge();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
	}

	private void params(String json) {
		env.putObject(CreateEffectiveAuthorizationRequestParameters.ENV_KEY, McpTestData.json(json));
	}

	@Test
	public void s256ChallengePasses() {
		params("{\"code_challenge\": \"" + CHALLENGE + "\", \"code_challenge_method\": \"S256\"}");
		cond.execute(env);
		assertThat(env.getString("code_challenge")).isEqualTo(CHALLENGE);
		assertThat(env.getString("code_challenge_method")).isEqualTo("S256");
	}

	@Test
	public void missingChallengeFails() {
		params("{\"code_challenge_method\": \"S256\"}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void missingMethodFails() {
		params("{\"code_challenge\": \"" + CHALLENGE + "\"}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void plainMethodFails() {
		params("{\"code_challenge\": \"" + CHALLENGE + "\", \"code_challenge_method\": \"plain\"}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void wrongLengthChallengeFails() {
		params("{\"code_challenge\": \"short\", \"code_challenge_method\": \"S256\"}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
