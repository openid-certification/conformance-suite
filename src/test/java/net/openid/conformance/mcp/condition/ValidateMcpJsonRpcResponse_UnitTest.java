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
public class ValidateMcpJsonRpcResponse_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private ValidateMcpJsonRpcResponse cond;

	@BeforeEach
	public void setUp() {
		cond = new ValidateMcpJsonRpcResponse();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putString("mcp_protocol_version", "2026-07-28");
		env.putObject("mcp_outgoing_request", McpTestData.json("{\"jsonrpc\": \"2.0\", \"id\": 5, \"method\": \"tools/list\"}"));
	}

	private void response(int status, String bodyJson) {
		JsonObject resp = new JsonObject();
		resp.addProperty("status", status);
		if (bodyJson != null) {
			resp.addProperty("body", bodyJson);
			resp.add("body_json", McpTestData.json(bodyJson));
		}
		env.putObject(CallMcpEndpoint.RESPONSE_KEY, resp);
	}

	@Test
	public void completeModernResultPasses() {
		response(200, "{\"jsonrpc\": \"2.0\", \"id\": 5, \"result\": {\"resultType\": \"complete\", \"tools\": [], \"_meta\": {\"io.modelcontextprotocol/serverInfo\": {\"name\": \"t\"}}}}");
		cond.execute(env);
		assertThat(env.getObject("mcp_result").has("tools")).isTrue();
	}

	@Test
	public void legacyResultWithoutResultTypePasses() {
		env.putString("mcp_protocol_version", "2025-11-25");
		response(200, "{\"jsonrpc\": \"2.0\", \"id\": 5, \"result\": {\"tools\": []}}");
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void modernResultWithoutResultTypeFails() {
		response(200, "{\"jsonrpc\": \"2.0\", \"id\": 5, \"result\": {\"tools\": []}}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void unrecognisedResultTypeFails() {
		response(200, "{\"jsonrpc\": \"2.0\", \"id\": 5, \"result\": {\"resultType\": \"partial\"}}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void non200Fails() {
		response(500, "{\"jsonrpc\": \"2.0\", \"id\": 5, \"result\": {\"resultType\": \"complete\"}}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void jsonRpcErrorFails() {
		response(200, "{\"jsonrpc\": \"2.0\", \"id\": 5, \"error\": {\"code\": -32601, \"message\": \"Method not found\"}}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void idMismatchFails() {
		response(200, "{\"jsonrpc\": \"2.0\", \"id\": 6, \"result\": {\"resultType\": \"complete\"}}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void stringIdDoesNotMatchNumericId() {
		response(200, "{\"jsonrpc\": \"2.0\", \"id\": \"5\", \"result\": {\"resultType\": \"complete\"}}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void missingBodyFails() {
		response(200, null);
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void wrongJsonrpcVersionFails() {
		response(200, "{\"jsonrpc\": \"1.0\", \"id\": 5, \"result\": {\"resultType\": \"complete\"}}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
