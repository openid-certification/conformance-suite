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
public class ValidateMcpToolsListResult_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private ValidateMcpToolsListResult cond;

	@BeforeEach
	public void setUp() {
		cond = new ValidateMcpToolsListResult();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
	}

	@Test
	public void toolsListPassesAndRecordsFirstTool() {
		env.putObject("mcp_result", McpTestData.json("{\"tools\": [{\"name\": \"echo\", \"inputSchema\": {\"type\": \"object\"}}, {\"name\": \"other\", \"inputSchema\": {\"type\": \"object\"}}]}"));
		cond.execute(env);
		assertThat(env.getString("mcp_tool_name")).isEqualTo("echo");
	}

	@Test
	public void emptyToolsFails() {
		env.putObject("mcp_result", McpTestData.json("{\"tools\": []}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void toolWithoutNameFails() {
		env.putObject("mcp_result", McpTestData.json("{\"tools\": [{\"inputSchema\": {\"type\": \"object\"}}]}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void toolWithoutInputSchemaFails() {
		env.putObject("mcp_result", McpTestData.json("{\"tools\": [{\"name\": \"echo\"}]}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void missingToolsFails() {
		env.putObject("mcp_result", McpTestData.json("{\"resultType\": \"complete\"}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
