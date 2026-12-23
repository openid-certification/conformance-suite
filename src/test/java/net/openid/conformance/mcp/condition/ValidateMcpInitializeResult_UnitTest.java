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
public class ValidateMcpInitializeResult_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private ValidateMcpInitializeResult cond;

	@BeforeEach
	public void setUp() {
		cond = new ValidateMcpInitializeResult();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putString("mcp_protocol_version", "2025-11-25");
		env.putObject(CallMcpEndpoint.RESPONSE_KEY, McpTestData.json("{\"status\": 200, \"headers\": {\"mcp-session-id\": \"test-session-0001\"}}"));
	}

	@Test
	public void validResultPassesAndStoresSession() {
		env.putObject("mcp_result", McpTestData.json("{\"protocolVersion\": \"2025-11-25\", \"capabilities\": {\"tools\": {}}, \"serverInfo\": {\"name\": \"test\", \"version\": \"0\"}}"));
		cond.execute(env);
		assertThat(env.getString("mcp_session_id")).isEqualTo("test-session-0001");
	}

	@Test
	public void noSessionHeaderIsFine() {
		env.putObject(CallMcpEndpoint.RESPONSE_KEY, McpTestData.json("{\"status\": 200, \"headers\": {}}"));
		env.putObject("mcp_result", McpTestData.json("{\"protocolVersion\": \"2025-11-25\", \"capabilities\": {\"tools\": {}}, \"serverInfo\": {\"name\": \"test\"}}"));
		cond.execute(env);
		assertThat(env.getString("mcp_session_id")).isNull();
	}

	@Test
	public void differentProtocolVersionFails() {
		env.putObject("mcp_result", McpTestData.json("{\"protocolVersion\": \"2025-06-18\", \"capabilities\": {\"tools\": {}}, \"serverInfo\": {\"name\": \"test\"}}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void missingServerInfoFails() {
		env.putObject("mcp_result", McpTestData.json("{\"protocolVersion\": \"2025-11-25\", \"capabilities\": {\"tools\": {}}}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void noToolsCapabilityFails() {
		env.putObject("mcp_result", McpTestData.json("{\"protocolVersion\": \"2025-11-25\", \"capabilities\": {}, \"serverInfo\": {\"name\": \"test\"}}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
