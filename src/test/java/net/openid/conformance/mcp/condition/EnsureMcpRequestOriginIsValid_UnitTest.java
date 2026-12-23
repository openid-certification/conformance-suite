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
public class EnsureMcpRequestOriginIsValid_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private EnsureMcpRequestOriginIsValid cond;

	@BeforeEach
	public void setUp() {
		cond = new EnsureMcpRequestOriginIsValid();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putString("base_url", McpTestData.BASE_URL + "/");
	}

	@Test
	public void noOriginPasses() {
		env.putObject("incoming_request", McpTestData.incomingRequest("POST", "{}", null));
		assertDoesNotThrow(() -> cond.execute(env));
		assertThat(env.containsObject(AbstractMcpRequestCheck.ERROR_KEY)).isFalse();
	}

	@Test
	public void ownOriginPasses() {
		env.putObject("incoming_request", McpTestData.incomingRequest("POST", "{\"origin\": \"HTTPS://suite.test.example:8443\"}", null));
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void foreignOriginIsRejectedWith403() {
		env.putObject("incoming_request", McpTestData.incomingRequest("POST", "{\"origin\": \"https://attacker.test.example\"}", null));
		assertThrows(ConditionError.class, () -> cond.execute(env));
		JsonObject err = env.getObject(AbstractMcpRequestCheck.ERROR_KEY);
		assertThat(OIDFJSON.getInt(err.get("http_status"))).isEqualTo(403);
		assertThat(err.has("code")).isFalse();
	}
}
