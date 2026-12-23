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
public class EnsureMcpRequestAcceptsJsonAndSse_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private EnsureMcpRequestAcceptsJsonAndSse cond;

	@BeforeEach
	public void setUp() {
		cond = new EnsureMcpRequestAcceptsJsonAndSse();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
	}

	private void accept(String value) {
		String headers = value == null ? "{}" : "{\"accept\": \"" + value + "\"}";
		env.putObject("incoming_request", McpTestData.incomingRequest("POST", headers, null));
	}

	@Test
	public void bothMediaTypesPass() {
		accept("application/json, text/event-stream");
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void parametersAndCaseAreTolerated() {
		accept("Text/Event-Stream;q=0.9, application/JSON");
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void jsonOnlyFailsWith406() {
		accept("application/json");
		assertThrows(ConditionError.class, () -> cond.execute(env));
		assertThat(OIDFJSON.getInt(env.getObject(AbstractMcpRequestCheck.ERROR_KEY).get("http_status"))).isEqualTo(406);
	}

	@Test
	public void missingAcceptFails() {
		accept(null);
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
