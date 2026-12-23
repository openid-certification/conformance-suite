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
public class ExtractMcpJsonRpcMessage_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private ExtractMcpJsonRpcMessage cond;

	@BeforeEach
	public void setUp() {
		cond = new ExtractMcpJsonRpcMessage();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
	}

	private void body(String body) {
		env.putObject("incoming_request", McpTestData.incomingRequest("POST", "{\"content-type\": \"application/json\"}", body));
	}

	private int rejectedCode() {
		assertThrows(ConditionError.class, () -> cond.execute(env));
		JsonObject err = env.getObject(AbstractMcpRequestCheck.ERROR_KEY);
		assertThat(OIDFJSON.getInt(err.get("http_status"))).isEqualTo(400);
		return OIDFJSON.getInt(err.get("code"));
	}

	@Test
	public void requestIsExtracted() {
		body("{\"jsonrpc\": \"2.0\", \"id\": 7, \"method\": \"tools/list\", \"params\": {}}");
		cond.execute(env);
		assertThat(env.getString("mcp_request_method")).isEqualTo("tools/list");
		assertThat(OIDFJSON.getInt(env.getObject("mcp_request").get("id"))).isEqualTo(7);
	}

	@Test
	public void notificationIsExtracted() {
		body("{\"jsonrpc\": \"2.0\", \"method\": \"notifications/initialized\"}");
		cond.execute(env);
		assertThat(env.getString("mcp_request_method")).isEqualTo("notifications/initialized");
	}

	@Test
	public void invalidJsonIsParseError() {
		body("{not json");
		assertThat(rejectedCode()).isEqualTo(-32700);
	}

	@Test
	public void batchIsInvalidRequest() {
		body("[{\"jsonrpc\": \"2.0\", \"id\": 1, \"method\": \"ping\"}]");
		assertThat(rejectedCode()).isEqualTo(-32600);
	}

	@Test
	public void missingJsonrpcIsInvalidRequest() {
		body("{\"id\": 1, \"method\": \"ping\"}");
		assertThat(rejectedCode()).isEqualTo(-32600);
	}

	@Test
	public void responseIsInvalidRequest() {
		body("{\"jsonrpc\": \"2.0\", \"id\": 1, \"result\": {}}");
		assertThat(rejectedCode()).isEqualTo(-32600);
	}

	@Test
	public void nullIdIsInvalidRequest() {
		body("{\"jsonrpc\": \"2.0\", \"id\": null, \"method\": \"ping\"}");
		assertThat(rejectedCode()).isEqualTo(-32600);
	}

	@Test
	public void noBodyIsInvalidRequest() {
		body(null);
		assertThat(rejectedCode()).isEqualTo(-32600);
	}
}
