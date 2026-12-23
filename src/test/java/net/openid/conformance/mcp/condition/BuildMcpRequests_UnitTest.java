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
	public void missingProtocolVersionFails() {
		assertThrows(ConditionError.class, () -> prepare(new BuildMcpServerDiscoverRequest()).execute(env));
	}
}
