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
public class ExtractMcpWwwAuthenticateChallenge_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private ExtractMcpWwwAuthenticateChallenge cond;

	private static final String PRM_URL = "https://suite.test.example:8443/.well-known/oauth-protected-resource/test/a/mcp-test/mcp";

	@BeforeEach
	public void setUp() {
		cond = new ExtractMcpWwwAuthenticateChallenge();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
	}

	private void response(String header) {
		JsonObject headers = new JsonObject();
		if (header != null) {
			headers.addProperty("www-authenticate", header);
		}
		JsonObject resp = new JsonObject();
		resp.addProperty("status", 401);
		resp.add("headers", headers);
		env.putObject(CallMcpEndpoint.RESPONSE_KEY, resp);
	}

	@Test
	public void bearerChallengeIsParsed() {
		response("Bearer resource_metadata=\"" + PRM_URL + "\", scope=\"mcp:tools mcp:tools:write\"");
		cond.execute(env);
		JsonObject parsed = env.getObject(ExtractMcpWwwAuthenticateChallenge.KEY);
		assertThat(OIDFJSON.getString(parsed.get("scheme"))).isEqualTo("Bearer");
		assertThat(env.getString(ExtractMcpWwwAuthenticateChallenge.KEY, "params.resource_metadata")).isEqualTo(PRM_URL);
		assertThat(env.getString(ExtractMcpWwwAuthenticateChallenge.KEY, "params.scope")).isEqualTo("mcp:tools mcp:tools:write");
	}

	@Test
	public void errorChallengeWithTokenParamsIsParsed() {
		response("Bearer error=invalid_token, error_description=\"The token \\\"expired\\\"\", resource_metadata=\"" + PRM_URL + "\"");
		cond.execute(env);
		assertThat(env.getString(ExtractMcpWwwAuthenticateChallenge.KEY, "params.error")).isEqualTo("invalid_token");
		assertThat(env.getString(ExtractMcpWwwAuthenticateChallenge.KEY, "params.error_description")).isEqualTo("The token \"expired\"");
		assertThat(env.getString(ExtractMcpWwwAuthenticateChallenge.KEY, "params.resource_metadata")).isEqualTo(PRM_URL);
	}

	@Test
	public void headerAsArrayIsAccepted() {
		JsonObject headers = new JsonObject();
		com.google.gson.JsonArray values = new com.google.gson.JsonArray();
		values.add("Bearer resource_metadata=\"" + PRM_URL + "\"");
		headers.add("www-authenticate", values);
		JsonObject resp = new JsonObject();
		resp.addProperty("status", 401);
		resp.add("headers", headers);
		env.putObject(CallMcpEndpoint.RESPONSE_KEY, resp);
		cond.execute(env);
		assertThat(env.getString(ExtractMcpWwwAuthenticateChallenge.KEY, "params.resource_metadata")).isEqualTo(PRM_URL);
	}

	@Test
	public void missingHeaderYieldsEmptyObject() {
		response(null);
		assertDoesNotThrow(() -> cond.execute(env));
		assertThat(env.getObject(ExtractMcpWwwAuthenticateChallenge.KEY).size()).isZero();
	}

	@Test
	public void nonBearerSchemeFails() {
		response("Basic realm=\"mcp\"");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void malformedParamsFail() {
		response("Bearer resource_metadata=\"unterminated");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void staticParseReturnsNullOnGarbage() {
		assertThat(ExtractMcpWwwAuthenticateChallenge.parse("")).isNull();
		assertThat(ExtractMcpWwwAuthenticateChallenge.parse("Bearer ===")).isNull();
		assertThat(OIDFJSON.getString(ExtractMcpWwwAuthenticateChallenge.parse("Bearer").get("scheme"))).isEqualTo("Bearer");
	}
}
