package net.openid.conformance.condition.client;

import com.google.gson.JsonObject;
import net.openid.conformance.condition.Condition.ConditionResult;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.testmodule.Environment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

public class BuildRedirectToEndSessionEndpoint_UnitTest {

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();
	private Environment env;
	private BuildRedirectToEndSessionEndpoint cond;

	@BeforeEach
	public void setUp() {
		env = new Environment();
		cond = new BuildRedirectToEndSessionEndpoint();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
	}

	private void setEndSessionEndpoint(String endSessionEndpoint) {
		JsonObject server = new JsonObject();
		server.addProperty("end_session_endpoint", endSessionEndpoint);
		env.putObject("server", server);
	}

	@Test
	public void parametersArePercentEncoded() {
		setEndSessionEndpoint("https://op.example.com/logout");
		JsonObject request = new JsonObject();
		request.addProperty("id_token_hint", "eyJhbGciOiJub25lIn0.e30.");
		request.addProperty("post_logout_redirect_uri", "https://rp.example.com/logged-out?a=b");
		request.addProperty("state", "a+b c;d");
		env.putObject("end_session_endpoint_request", request);

		cond.execute(env);

		assertThat(env.getString("redirect_to_end_session_endpoint")).isEqualTo("https://op.example.com/logout"
			+ "?id_token_hint=eyJhbGciOiJub25lIn0.e30."
			+ "&post_logout_redirect_uri=https%3A%2F%2Frp.example.com%2Flogged-out%3Fa%3Db"
			+ "&state=a%2Bb%20c%3Bd");
	}

	@Test
	public void existingEndpointQueryIsRetained() {
		setEndSessionEndpoint("https://op.example.com/logout?tenant=a%20b");
		JsonObject request = new JsonObject();
		request.addProperty("client_id", "s6BhdRkqt3");
		env.putObject("end_session_endpoint_request", request);

		cond.execute(env);

		assertThat(env.getString("redirect_to_end_session_endpoint"))
			.isEqualTo("https://op.example.com/logout?tenant=a%20b&client_id=s6BhdRkqt3");
	}
}
