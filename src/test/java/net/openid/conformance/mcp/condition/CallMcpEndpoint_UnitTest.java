package net.openid.conformance.mcp.condition;

import com.google.gson.JsonObject;
import io.specto.hoverfly.junit.core.Hoverfly;
import io.specto.hoverfly.junit.dsl.HoverflyDsl;
import io.specto.hoverfly.junit5.HoverflyExtension;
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

import static io.specto.hoverfly.junit.core.SimulationSource.dsl;
import static io.specto.hoverfly.junit.dsl.HoverflyDsl.service;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonElement;

@ExtendWith(MockitoExtension.class)
@ExtendWith(HoverflyExtension.class)
public class CallMcpEndpoint_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private CallMcpEndpoint cond;

	private static final String RESULT = "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"resultType\":\"complete\",\"tools\":[]}}";

	@BeforeEach
	public void setUp(Hoverfly hoverfly) {
		hoverfly.simulate(dsl(
			service("mcp-json.test.example")
				.post("/mcp")
				.anyBody()
				.willReturn(HoverflyDsl.response().status(200).header("Content-Type", "application/json").body(RESULT)),
			service("mcp-sse.test.example")
				.post("/mcp")
				.anyBody()
				.willReturn(HoverflyDsl.response().status(200).header("Content-Type", "text/event-stream")
					.body("event: message\ndata: {\"jsonrpc\":\"2.0\",\"method\":\"notifications/progress\",\"params\":{}}\n\n"
						+ "event: message\ndata: " + RESULT + "\n\n")),
			service("mcp-401.test.example")
				.post("/mcp")
				.anyBody()
				.willReturn(HoverflyDsl.response().status(401)
					.header("WWW-Authenticate", "Bearer resource_metadata=\"http://mcp-401.test.example/.well-known/oauth-protected-resource/mcp\"")),
			service("mcp-garbage.test.example")
				.post("/mcp")
				.anyBody()
				.willReturn(HoverflyDsl.response().status(200).header("Content-Type", "application/json").body("not json"))));
		hoverfly.resetJournal();

		cond = new CallMcpEndpoint();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putString("mcp_protocol_version", "2026-07-28");
		env.putObject("mcp_outgoing_request", McpTestData.json("{\"jsonrpc\": \"2.0\", \"id\": 1, \"method\": \"tools/list\", \"params\": {}}"));
		env.putObject("access_token", McpTestData.json("{\"value\": \"" + McpTestData.TEST_TOKEN + "\", \"type\": \"Bearer\"}"));
	}

	@Test
	public void jsonResponseIsStored(Hoverfly hoverfly) {
		env.putString("mcp_endpoint_url", "http://mcp-json.test.example/mcp");
		cond.execute(env);
		JsonObject resp = env.getObject(CallMcpEndpoint.RESPONSE_KEY);
		assertThat(OIDFJSON.getInt(resp.get("status"))).isEqualTo(200);
		assertThat(OIDFJSON.getInt(resp.getAsJsonObject("body_json").get("id"))).isEqualTo(1);
		assertThat(resp.has("body_was_event_stream")).isFalse();

		hoverfly.verify(service("mcp-json.test.example").post("/mcp")
			.header("Authorization", "Bearer " + McpTestData.TEST_TOKEN)
			.header("MCP-Protocol-Version", "2026-07-28")
			.header("Mcp-Method", "tools/list")
			.anyBody());
	}

	@Test
	public void sseResponseIsUnwrappedToMatchingMessage() {
		env.putString("mcp_endpoint_url", "http://mcp-sse.test.example/mcp");
		cond.execute(env);
		JsonObject resp = env.getObject(CallMcpEndpoint.RESPONSE_KEY);
		assertThat(OIDFJSON.getBoolean(resp.get("body_was_event_stream"))).isTrue();
		assertThat(OIDFJSON.getInt(resp.getAsJsonObject("body_json").get("id"))).isEqualTo(1);
		assertThat(resp.getAsJsonObject("body_json").has("result")).isTrue();
	}

	@Test
	public void unauthenticatedProbeOmitsAuthorizationAndKeeps401(Hoverfly hoverfly) {
		env.putBoolean("mcp_send_access_token", false);
		env.putString("mcp_endpoint_url", "http://mcp-401.test.example/mcp");
		assertDoesNotThrow(() -> cond.execute(env));
		JsonObject resp = env.getObject(CallMcpEndpoint.RESPONSE_KEY);
		assertThat(OIDFJSON.getInt(resp.get("status"))).isEqualTo(401);
		assertThat(resp.getAsJsonObject("headers").has("www-authenticate")).isTrue();
		assertThat(resp.has("body_json")).isFalse();
		hoverfly.verify(service("mcp-401.test.example").post("/mcp").header("Authorization", "Bearer " + McpTestData.TEST_TOKEN).anyBody(), io.specto.hoverfly.junit.verification.HoverflyVerifications.never());
	}

	@Test
	public void toolsCallSendsMcpNameHeader(Hoverfly hoverfly) {
		env.putString("mcp_endpoint_url", "http://mcp-json.test.example/mcp");
		env.putObject("mcp_outgoing_request", McpTestData.json("{\"jsonrpc\": \"2.0\", \"id\": 1, \"method\": \"tools/call\", \"params\": {\"name\": \"echo\", \"arguments\": {}}}"));
		cond.execute(env);
		hoverfly.verify(service("mcp-json.test.example").post("/mcp").header("Mcp-Method", "tools/call").header("Mcp-Name", "echo").anyBody());
	}

	@Test
	public void legacyRequestSendsSessionIdAndNoMcpMethod(Hoverfly hoverfly) {
		env.putString("mcp_protocol_version", "2025-11-25");
		env.putString("mcp_session_id", "test-session-0001");
		env.putString("mcp_endpoint_url", "http://mcp-json.test.example/mcp");
		cond.execute(env);
		hoverfly.verify(service("mcp-json.test.example").post("/mcp").header("Mcp-Session-Id", "test-session-0001").header("MCP-Protocol-Version", "2025-11-25").anyBody());
		hoverfly.verify(service("mcp-json.test.example").post("/mcp").header("Mcp-Method", "tools/list").anyBody(), io.specto.hoverfly.junit.verification.HoverflyVerifications.never());
	}

	@Test
	public void unparseableBodyRecordsParseError() {
		env.putString("mcp_endpoint_url", "http://mcp-garbage.test.example/mcp");
		cond.execute(env);
		JsonObject resp = env.getObject(CallMcpEndpoint.RESPONSE_KEY);
		assertThat(resp.has("body_json")).isFalse();
		assertThat(resp.has("body_json_parse_error")).isTrue();
	}

	@Test
	public void encodeHeaderValueUsesSentinelOnlyWhenNeeded() {
		assertThat(CallMcpEndpoint.encodeHeaderValue("echo")).isEqualTo("echo");
		assertThat(CallMcpEndpoint.encodeHeaderValue("with space\tand tab")).isEqualTo("with space\tand tab");
		assertThat(CallMcpEndpoint.encodeHeaderValue("écho")).isEqualTo("=?base64?w6ljaG8=?=");
		assertThat(CallMcpEndpoint.encodeHeaderValue("")).startsWith("=?base64?");
		assertThat(CallMcpEndpoint.encodeHeaderValue("=?base64?literal?=")).isEqualTo("=?base64?PT9iYXNlNjQ/bGl0ZXJhbD89?=");
	}

	@Test
	public void extractFromEventStreamPrefersMatchingIdElseLast() {
		JsonObject request = McpTestData.json("{\"jsonrpc\": \"2.0\", \"id\": 9, \"method\": \"ping\"}");
		String stream = "data: {\"jsonrpc\":\"2.0\",\"id\":9,\"result\":{}}\n\ndata: {\"jsonrpc\":\"2.0\",\"id\":10,\"result\":{}}\n\n";
		JsonElement matched = CallMcpEndpoint.extractJsonRpcFromEventStream(stream, request);
		assertThat(OIDFJSON.getInt(matched.getAsJsonObject().get("id"))).isEqualTo(9);

		String noMatch = ": comment\r\ndata: {\"a\":1}\r\n\r\ndata: {\"b\":\r\ndata: 2}\r\n";
		JsonElement last = CallMcpEndpoint.extractJsonRpcFromEventStream(noMatch, request);
		assertThat(OIDFJSON.getInt(last.getAsJsonObject().get("b"))).isEqualTo(2);

		assertThat(CallMcpEndpoint.extractJsonRpcFromEventStream("", request)).isNull();
	}
}
