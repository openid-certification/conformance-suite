package net.openid.conformance.condition.as.logout;

import com.google.gson.JsonObject;
import net.openid.conformance.condition.Condition.ConditionResult;
import net.openid.conformance.condition.ConditionError;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.testmodule.Environment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class CreateRPFrontChannelLogoutRequestUrl_UnitTest {

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();
	private Environment env;
	private CreateRPFrontChannelLogoutRequestUrl cond;

	@BeforeEach
	public void setUp() {
		env = new Environment();
		cond = new CreateRPFrontChannelLogoutRequestUrl();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putString("issuer", "https://op.example.com/test/a/alias/");
		JsonObject sessionStateData = new JsonObject();
		sessionStateData.addProperty("sid", "aB1 #%&+=?");
		env.putObject("session_state_data", sessionStateData);
	}

	private void setClient(String frontchannelLogoutUri, Boolean sessionRequired) {
		JsonObject client = new JsonObject();
		if (frontchannelLogoutUri != null) {
			client.addProperty("frontchannel_logout_uri", frontchannelLogoutUri);
		}
		if (sessionRequired != null) {
			client.addProperty("frontchannel_logout_session_required", sessionRequired);
		}
		env.putObject("client", client);
	}

	@Test
	public void issAndSidArePercentEncoded() {
		setClient("https://rp.example.com/fc-logout", true);

		cond.execute(env);

		assertThat(env.getString("rp_frontchannel_logout_uri_request_url")).isEqualTo("https://rp.example.com/fc-logout"
			+ "?iss=https%3A%2F%2Fop.example.com%2Ftest%2Fa%2Falias%2F&sid=aB1%20%23%25%26%2B%3D%3F");
	}

	@Test
	public void existingQueryOnLogoutUriIsRetained() {
		setClient("https://rp.example.com/fc-logout?app=1", true);

		cond.execute(env);

		assertThat(env.getString("rp_frontchannel_logout_uri_request_url"))
			.startsWith("https://rp.example.com/fc-logout?app=1&iss=");
	}

	@Test
	public void noParametersAddedWhenSessionNotRequired() {
		setClient("https://rp.example.com/fc-logout", null);

		cond.execute(env);

		assertThat(env.getString("rp_frontchannel_logout_uri_request_url")).isEqualTo("https://rp.example.com/fc-logout");
	}

	@Test
	public void missingLogoutUriFails() {
		setClient(null, true);

		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
