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
public class ValidateMcpServerDiscoverResult_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private ValidateMcpServerDiscoverResult cond;

	@BeforeEach
	public void setUp() {
		cond = new ValidateMcpServerDiscoverResult();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putString("mcp_protocol_version", "2026-07-28");
	}

	@Test
	public void pinnedVersionAndToolsPass() {
		env.putObject("mcp_result", McpTestData.json("{\"resultType\": \"complete\", \"supportedVersions\": [\"2026-07-28\", \"2025-11-25\"], \"capabilities\": {\"tools\": {}}}"));
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void missingPinnedVersionFails() {
		env.putObject("mcp_result", McpTestData.json("{\"supportedVersions\": [\"2025-11-25\"], \"capabilities\": {\"tools\": {}}}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void noToolsCapabilityFails() {
		env.putObject("mcp_result", McpTestData.json("{\"supportedVersions\": [\"2026-07-28\"], \"capabilities\": {\"prompts\": {}}}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void missingSupportedVersionsFails() {
		env.putObject("mcp_result", McpTestData.json("{\"capabilities\": {\"tools\": {}}}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
