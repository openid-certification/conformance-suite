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
public class EnsureMcpRequestHasRequiredMeta_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private EnsureMcpRequestHasRequiredMeta cond;

	@BeforeEach
	public void setUp() {
		cond = new EnsureMcpRequestHasRequiredMeta();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
	}

	private void assertInvalidParams() {
		assertThrows(ConditionError.class, () -> cond.execute(env));
		JsonObject err = env.getObject(AbstractMcpRequestCheck.ERROR_KEY);
		assertThat(OIDFJSON.getInt(err.get("http_status"))).isEqualTo(400);
		assertThat(OIDFJSON.getInt(err.get("code"))).isEqualTo(-32602);
	}

	@Test
	public void fullMetaPasses() {
		env.putObject("mcp_request", McpTestData.json(McpTestData.modernBody("tools/list", "1", null)));
		cond.execute(env);
		assertThat(env.getString("mcp_request_protocol_version")).isEqualTo("2026-07-28");
	}

	@Test
	public void clientInfoIsOptional() {
		env.putObject("mcp_request", McpTestData.json("{\"jsonrpc\": \"2.0\", \"id\": 1, \"method\": \"ping\", \"params\": {\"_meta\": {"
			+ "\"io.modelcontextprotocol/protocolVersion\": \"2026-07-28\", \"io.modelcontextprotocol/clientCapabilities\": {}}}}"));
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void noParamsFails() {
		env.putObject("mcp_request", McpTestData.json("{\"jsonrpc\": \"2.0\", \"id\": 1, \"method\": \"ping\"}"));
		assertInvalidParams();
	}

	@Test
	public void missingProtocolVersionFails() {
		env.putObject("mcp_request", McpTestData.json("{\"jsonrpc\": \"2.0\", \"id\": 1, \"method\": \"ping\", \"params\": {\"_meta\": {"
			+ "\"io.modelcontextprotocol/clientCapabilities\": {}}}}"));
		assertInvalidParams();
	}

	@Test
	public void missingClientCapabilitiesFails() {
		env.putObject("mcp_request", McpTestData.json("{\"jsonrpc\": \"2.0\", \"id\": 1, \"method\": \"ping\", \"params\": {\"_meta\": {"
			+ "\"io.modelcontextprotocol/protocolVersion\": \"2026-07-28\"}}}"));
		assertInvalidParams();
	}
}
