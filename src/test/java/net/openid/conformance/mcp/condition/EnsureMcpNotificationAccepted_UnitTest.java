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
public class EnsureMcpNotificationAccepted_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private EnsureMcpNotificationAccepted cond;

	@BeforeEach
	public void setUp() {
		cond = new EnsureMcpNotificationAccepted();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
	}

	@Test
	public void emptyBody202Passes() {
		env.putObject(CallMcpEndpoint.RESPONSE_KEY, McpTestData.json("{\"status\": 202, \"body\": \"\"}"));
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void noBody202Passes() {
		env.putObject(CallMcpEndpoint.RESPONSE_KEY, McpTestData.json("{\"status\": 202}"));
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void nullBody202Passes() {
		// the shape the HTTP client actually stores for an empty response body
		env.putObject(CallMcpEndpoint.RESPONSE_KEY, McpTestData.json("{\"status\": 202, \"body\": null}"));
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void status200Fails() {
		env.putObject(CallMcpEndpoint.RESPONSE_KEY, McpTestData.json("{\"status\": 200, \"body\": \"\"}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void bodyWith202Fails() {
		env.putObject(CallMcpEndpoint.RESPONSE_KEY, McpTestData.json("{\"status\": 202, \"body\": \"{}\"}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
