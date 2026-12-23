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
public class EnsureMcpLegacyProtocolVersionHeader_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private EnsureMcpLegacyProtocolVersionHeader cond;

	@BeforeEach
	public void setUp() {
		cond = new EnsureMcpLegacyProtocolVersionHeader();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putString("mcp_supported_protocol_versions", "2025-11-25");
	}

	private void request(String headers, String body) {
		JsonObject req = McpTestData.incomingRequest("POST", headers, body);
		env.putObject("incoming_request", req);
		env.putObject("mcp_request", req.getAsJsonObject("body_json"));
	}

	@Test
	public void supportedHeaderPasses() {
		request("{\"mcp-protocol-version\": \"2025-11-25\"}", "{\"jsonrpc\": \"2.0\", \"id\": 1, \"method\": \"tools/list\"}");
		cond.execute(env);
		assertThat(env.getString("mcp_request_protocol_version")).isEqualTo("2025-11-25");
	}

	@Test
	public void initializeWithoutHeaderPasses() {
		request("{}", "{\"jsonrpc\": \"2.0\", \"id\": 1, \"method\": \"initialize\", \"params\": {\"protocolVersion\": \"2025-11-25\"}}");
		cond.execute(env);
		assertThat(env.getString("mcp_request_protocol_version")).isEqualTo("2025-11-25");
	}

	@Test
	public void missingHeaderAfterInitializeFailsButAssumesLegacyVersion() {
		request("{}", "{\"jsonrpc\": \"2.0\", \"id\": 1, \"method\": \"tools/list\"}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
		assertThat(env.getString("mcp_request_protocol_version")).isEqualTo("2025-03-26");
		// not a rejection: the spec says the server SHOULD assume 2025-03-26
		assertThat(env.containsObject(AbstractMcpRequestCheck.ERROR_KEY)).isFalse();
	}

	@Test
	public void unsupportedHeaderIsRejectedWith400() {
		request("{\"mcp-protocol-version\": \"1999-01-01\"}", "{\"jsonrpc\": \"2.0\", \"id\": 1, \"method\": \"tools/list\"}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
		assertThat(OIDFJSON.getInt(env.getObject(AbstractMcpRequestCheck.ERROR_KEY).get("http_status"))).isEqualTo(400);
	}
}
