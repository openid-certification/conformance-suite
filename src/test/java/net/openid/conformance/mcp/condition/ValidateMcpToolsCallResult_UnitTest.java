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
public class ValidateMcpToolsCallResult_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private ValidateMcpToolsCallResult cond;

	@BeforeEach
	public void setUp() {
		cond = new ValidateMcpToolsCallResult();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
	}

	@Test
	public void textContentPasses() {
		env.putObject("mcp_result", McpTestData.json("{\"content\": [{\"type\": \"text\", \"text\": \"conformance suite test input\"}], \"isError\": false}"));
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void emptyContentPasses() {
		env.putObject("mcp_result", McpTestData.json("{\"content\": []}"));
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void isErrorTrueFails() {
		env.putObject("mcp_result", McpTestData.json("{\"content\": [{\"type\": \"text\", \"text\": \"boom\"}], \"isError\": true}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void missingContentFails() {
		env.putObject("mcp_result", McpTestData.json("{\"isError\": false}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void untypedContentFails() {
		env.putObject("mcp_result", McpTestData.json("{\"content\": [{\"text\": \"x\"}]}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
