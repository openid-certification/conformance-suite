package net.openid.conformance.mcp.condition;

import com.google.gson.JsonObject;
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
public class ValidateMcpBearerAccessToken_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private ValidateMcpBearerAccessToken cond;

	@BeforeEach
	public void setUp() {
		cond = new ValidateMcpBearerAccessToken();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putString("access_token", McpTestData.TEST_TOKEN);
	}

	private String assertRejected401() {
		assertThrows(ConditionError.class, () -> cond.execute(env));
		assertThat(OIDFJSON.getInt(env.getObject(AbstractMcpRequestCheck.ERROR_KEY).get("http_status"))).isEqualTo(401);
		return env.getString("mcp_token_outcome");
	}

	@Test
	public void issuedTokenIsValid() {
		env.putObject("incoming_request", McpTestData.incomingRequest("POST", "{\"authorization\": \"Bearer " + McpTestData.TEST_TOKEN + "\"}", null));
		cond.execute(env);
		assertThat(env.getString("mcp_token_outcome")).isEqualTo("valid");
	}

	@Test
	public void noHeaderIsMissingButNotAnError() {
		env.putObject("incoming_request", McpTestData.incomingRequest("POST", "{}", null));
		assertDoesNotThrow(() -> cond.execute(env));
		assertThat(env.getString("mcp_token_outcome")).isEqualTo("missing");
		assertThat(env.containsObject(AbstractMcpRequestCheck.ERROR_KEY)).isFalse();
	}

	@Test
	public void wrongTokenIsInvalid() {
		env.putObject("incoming_request", McpTestData.incomingRequest("POST", "{\"authorization\": \"Bearer not-the-issued-token\"}", null));
		assertThat(assertRejected401()).isEqualTo("invalid");
	}

	@Test
	public void nonBearerSchemeIsInvalid() {
		env.putObject("incoming_request", McpTestData.incomingRequest("POST", "{\"authorization\": \"Basic dGVzdDp0ZXN0\"}", null));
		assertThat(assertRejected401()).isEqualTo("invalid");
	}

	@Test
	public void tokenInQueryStringIsInvalid() {
		JsonObject req = McpTestData.incomingRequest("POST", "{\"authorization\": \"Bearer " + McpTestData.TEST_TOKEN + "\"}", null);
		req.getAsJsonObject("query_string_params").addProperty("access_token", McpTestData.TEST_TOKEN);
		env.putObject("incoming_request", req);
		assertThat(assertRejected401()).isEqualTo("invalid");
	}

	@Test
	public void tokenBeforeAnyWasIssuedIsInvalid() {
		env.removeNativeValue("access_token");
		env.putObject("incoming_request", McpTestData.incomingRequest("POST", "{\"authorization\": \"Bearer " + McpTestData.TEST_TOKEN + "\"}", null));
		assertThat(assertRejected401()).isEqualTo("invalid");
	}
}
