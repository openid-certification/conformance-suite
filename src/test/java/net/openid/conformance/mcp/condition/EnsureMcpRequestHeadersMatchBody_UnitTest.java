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

import java.nio.charset.StandardCharsets;
import java.util.Base64;

@ExtendWith(MockitoExtension.class)
public class EnsureMcpRequestHeadersMatchBody_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private EnsureMcpRequestHeadersMatchBody cond;

	@BeforeEach
	public void setUp() {
		cond = new EnsureMcpRequestHeadersMatchBody();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
	}

	private void request(String headers, String body) {
		JsonObject req = McpTestData.incomingRequest("POST", headers, body);
		env.putObject("incoming_request", req);
		env.putObject("mcp_request", req.getAsJsonObject("body_json"));
	}

	private void assertMismatch() {
		assertThrows(ConditionError.class, () -> cond.execute(env));
		JsonObject err = env.getObject(AbstractMcpRequestCheck.ERROR_KEY);
		assertThat(OIDFJSON.getInt(err.get("http_status"))).isEqualTo(400);
		assertThat(OIDFJSON.getInt(err.get("code"))).isEqualTo(-32020);
	}

	@Test
	public void matchingHeadersPass() {
		request(McpTestData.modernHeaders("tools/call", "echo"), McpTestData.modernBody("tools/call", "1", "\"name\": \"echo\", \"arguments\": {\"text\": \"hi\"}"));
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void toolsListWithoutNameHeaderPasses() {
		request(McpTestData.modernHeaders("tools/list", null), McpTestData.modernBody("tools/list", "2", null));
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void base64SentinelNamePasses() {
		String name = "écho ✓";
		String encoded = "=?base64?" + Base64.getEncoder().encodeToString(name.getBytes(StandardCharsets.UTF_8)) + "?=";
		request(McpTestData.modernHeaders("tools/call", encoded), McpTestData.modernBody("tools/call", "3", "\"name\": \"" + name + "\""));
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void notificationNeedsNoHeaders() {
		request("{}", "{\"jsonrpc\": \"2.0\", \"method\": \"notifications/progress\", \"params\": {}}");
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void methodMismatchFails() {
		request(McpTestData.modernHeaders("tools/list", null), McpTestData.modernBody("tools/call", "4", "\"name\": \"echo\""));
		assertMismatch();
	}

	@Test
	public void missingProtocolVersionHeaderFails() {
		request("{\"mcp-method\": \"tools/list\"}", McpTestData.modernBody("tools/list", "5", null));
		assertMismatch();
	}

	@Test
	public void protocolVersionMismatchFails() {
		request("{\"mcp-method\": \"tools/list\", \"mcp-protocol-version\": \"2025-11-25\"}", McpTestData.modernBody("tools/list", "6", null));
		assertMismatch();
	}

	@Test
	public void missingNameForToolsCallFails() {
		request(McpTestData.modernHeaders("tools/call", null), McpTestData.modernBody("tools/call", "7", "\"name\": \"echo\""));
		assertMismatch();
	}

	@Test
	public void nameMismatchFails() {
		request(McpTestData.modernHeaders("tools/call", "other"), McpTestData.modernBody("tools/call", "8", "\"name\": \"echo\""));
		assertMismatch();
	}
}
