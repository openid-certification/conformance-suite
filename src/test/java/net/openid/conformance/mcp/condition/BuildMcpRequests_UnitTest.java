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

/**
 * Covers the request builders: {@link BuildMcpServerDiscoverRequest}, {@link BuildMcpToolsListRequest},
 * {@link BuildMcpToolsCallRequest}, {@link BuildMcpInitializeRequest}, {@link BuildMcpInitializedNotification}.
 */
@ExtendWith(MockitoExtension.class)
public class BuildMcpRequests_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private <T extends AbstractBuildMcpRequest> T prepare(T cond) {
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		return cond;
	}

	@Test
	public void modernDiscoverRequestCarriesMetaAndIncrementingIds() {
		env.putString("mcp_protocol_version", "2026-07-28");
		prepare(new BuildMcpServerDiscoverRequest()).execute(env);
		JsonObject first = env.getObject("mcp_outgoing_request");
		assertThat(OIDFJSON.getString(first.get("jsonrpc"))).isEqualTo("2.0");
		assertThat(OIDFJSON.getString(first.get("method"))).isEqualTo("server/discover");
		assertThat(OIDFJSON.getLong(first.get("id"))).isEqualTo(1);
		JsonObject meta = first.getAsJsonObject("params").getAsJsonObject("_meta");
		assertThat(OIDFJSON.getString(meta.get("io.modelcontextprotocol/protocolVersion"))).isEqualTo("2026-07-28");
		assertThat(meta.getAsJsonObject("io.modelcontextprotocol/clientCapabilities")).isNotNull();
		assertThat(meta.getAsJsonObject("io.modelcontextprotocol/clientInfo").get("name")).isNotNull();

		prepare(new BuildMcpToolsListRequest()).execute(env);
		assertThat(OIDFJSON.getLong(env.getObject("mcp_outgoing_request").get("id"))).isEqualTo(2);
	}

	@Test
	public void legacyInitializeRequestHasNoMeta() {
		env.putString("mcp_protocol_version", "2025-11-25");
		prepare(new BuildMcpInitializeRequest()).execute(env);
		JsonObject msg = env.getObject("mcp_outgoing_request");
		assertThat(OIDFJSON.getString(msg.get("method"))).isEqualTo("initialize");
		JsonObject params = msg.getAsJsonObject("params");
		assertThat(OIDFJSON.getString(params.get("protocolVersion"))).isEqualTo("2025-11-25");
		assertThat(params.has("capabilities")).isTrue();
		assertThat(params.has("clientInfo")).isTrue();
		assertThat(params.has("_meta")).isFalse();
	}

	@Test
	public void legacyToolsListHasNoParams() {
		env.putString("mcp_protocol_version", "2025-11-25");
		prepare(new BuildMcpToolsListRequest()).execute(env);
		assertThat(env.getObject("mcp_outgoing_request").has("params")).isFalse();
	}

	@Test
	public void initializedNotificationHasNoId() {
		env.putString("mcp_protocol_version", "2025-11-25");
		prepare(new BuildMcpInitializedNotification()).execute(env);
		JsonObject msg = env.getObject("mcp_outgoing_request");
		assertThat(OIDFJSON.getString(msg.get("method"))).isEqualTo("notifications/initialized");
		assertThat(msg.has("id")).isFalse();
	}

	@Test
	public void toolsCallUsesDiscoveredToolName() {
		env.putString("mcp_protocol_version", "2026-07-28");
		env.putString("mcp_tool_name", "echo");
		prepare(new BuildMcpToolsCallRequest()).execute(env);
		JsonObject params = env.getObject("mcp_outgoing_request").getAsJsonObject("params");
		assertThat(OIDFJSON.getString(params.get("name"))).isEqualTo("echo");
		assertThat(OIDFJSON.getString(params.getAsJsonObject("arguments").get("text"))).isEqualTo(BuildMcpToolsCallRequest.TEST_ARGUMENT);
		assertThat(params.has("_meta")).isTrue();
	}

	@Test
	public void toolsCallWithoutToolNameFails() {
		env.putString("mcp_protocol_version", "2026-07-28");
		assertThrows(ConditionError.class, () -> prepare(new BuildMcpToolsCallRequest()).execute(env));
	}

	@Test
	public void toolsCallArgumentsFollowTheToolsInputSchema() {
		// a tool whose only required argument is not called "text" (as seen at an interop partner)
		env.putString("mcp_protocol_version", "2025-11-25");
		env.putString("mcp_tool_name", "governed_echo");
		env.putObject("mcp_tool", McpTestData.json("{\"name\":\"governed_echo\",\"inputSchema\":{\"type\":\"object\","
			+ "\"properties\":{\"message\":{\"type\":\"string\"},\"count\":{\"type\":\"integer\"},\"loud\":{\"type\":\"boolean\"},"
			+ "\"mode\":{\"type\":\"string\",\"enum\":[\"fast\",\"slow\"]},\"optional\":{\"type\":\"string\"}},"
			+ "\"required\":[\"message\",\"count\",\"loud\",\"mode\"]}}"));
		prepare(new BuildMcpToolsCallRequest()).execute(env);
		JsonObject arguments = env.getObject("mcp_outgoing_request").getAsJsonObject("params").getAsJsonObject("arguments");
		assertThat(OIDFJSON.getString(arguments.get("message"))).isEqualTo(BuildMcpToolsCallRequest.TEST_ARGUMENT);
		assertThat(OIDFJSON.getInt(arguments.get("count"))).isEqualTo(1);
		assertThat(OIDFJSON.getBoolean(arguments.get("loud"))).isTrue();
		assertThat(OIDFJSON.getString(arguments.get("mode"))).isEqualTo("fast");
		assertThat(arguments.has("optional")).isFalse();
		assertThat(arguments.has("text")).isFalse();
	}

	@Test
	public void toolsCallWithNoRequiredListFillsFirstStringProperty() {
		env.putString("mcp_protocol_version", "2025-11-25");
		env.putString("mcp_tool_name", "echo");
		env.putObject("mcp_tool", McpTestData.json("{\"name\":\"echo\",\"inputSchema\":{\"type\":\"object\","
			+ "\"properties\":{\"n\":{\"type\":\"integer\"},\"msg\":{\"type\":\"string\"}}}}"));
		prepare(new BuildMcpToolsCallRequest()).execute(env);
		JsonObject arguments = env.getObject("mcp_outgoing_request").getAsJsonObject("params").getAsJsonObject("arguments");
		assertThat(arguments.keySet()).containsExactly("msg");
	}

	@Test
	public void toolsCallWithNoPropertiesSendsEmptyArguments() {
		env.putString("mcp_protocol_version", "2025-11-25");
		env.putString("mcp_tool_name", "ping");
		env.putObject("mcp_tool", McpTestData.json("{\"name\":\"ping\",\"inputSchema\":{\"type\":\"object\"}}"));
		prepare(new BuildMcpToolsCallRequest()).execute(env);
		JsonObject arguments = env.getObject("mcp_outgoing_request").getAsJsonObject("params").getAsJsonObject("arguments");
		assertThat(arguments.isEmpty()).isTrue();
	}

	@Test
	public void missingProtocolVersionFails() {
		assertThrows(ConditionError.class, () -> prepare(new BuildMcpServerDiscoverRequest()).execute(env));
	}
}
