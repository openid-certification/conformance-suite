package net.openid.conformance.condition.client;

import com.google.gson.JsonObject;
import net.openid.conformance.condition.Condition.ConditionResult;
import net.openid.conformance.condition.ConditionError;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.testmodule.Environment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

public class EnsureScopeInClientConfigurationDoesNotContainOpenId_UnitTest {

	private final Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private EnsureScopeInClientConfigurationDoesNotContainOpenId cond;

	@BeforeEach
	public void setUp() {
		cond = new EnsureScopeInClientConfigurationDoesNotContainOpenId();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
	}

	private void setScope(String scope) {
		JsonObject client = new JsonObject();
		if (scope != null) {
			client.addProperty("scope", scope);
		}
		JsonObject config = new JsonObject();
		config.add("client", client);
		env.putObject("config", config);
	}

	@Test
	public void testEvaluate_noOpenid() {
		setScope("accounts payments");
		cond.execute(env);
	}

	@Test
	public void testEvaluate_openidAsSubstring() {
		setScope("openid_extra accounts");
		cond.execute(env);
	}

	@Test
	public void testEvaluate_noScope() {
		setScope(null);
		cond.execute(env);
	}

	@Test
	public void testEvaluate_openidOnly() {
		setScope("openid");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void testEvaluate_openidAmongOthers() {
		setScope("accounts openid payments");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
