package net.openid.conformance.mcp;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import net.openid.conformance.testmodule.OIDFJSON;

public class JsonRpc_UnitTest {

	private static JsonObject json(String s) {
		return JsonParser.parseString(s).getAsJsonObject();
	}

	@Test
	public void buildersProduceJsonRpc20Messages() {
		JsonObject req = JsonRpc.request(new JsonPrimitive(1), "ping", null);
		assertThat(OIDFJSON.getString(req.get("jsonrpc"))).isEqualTo("2.0");
		assertThat(req.has("params")).isFalse();
		assertThat(JsonRpc.isRequest(req)).isTrue();
		assertThat(JsonRpc.isNotification(req)).isFalse();

		JsonObject note = JsonRpc.notification("notifications/initialized", new JsonObject());
		assertThat(note.has("id")).isFalse();
		assertThat(JsonRpc.isNotification(note)).isTrue();

		JsonObject res = JsonRpc.result(new JsonPrimitive("a"), new JsonObject());
		assertThat(JsonRpc.isResponse(res)).isTrue();
		assertThat(JsonRpc.result(null, new JsonObject()).get("id").isJsonNull()).isTrue();

		JsonObject err = JsonRpc.error(new JsonPrimitive(2), -32601, "Method not found", null);
		assertThat(JsonRpc.isResponse(err)).isTrue();
		assertThat(JsonRpc.getErrorCode(err)).isEqualTo(-32601);
		assertThat(JsonRpc.error(null, -32700, "Parse error", null).has("id")).isFalse();
	}

	@Test
	public void idValidation() {
		assertThat(JsonRpc.hasValidId(json("{\"id\": 1}"))).isTrue();
		assertThat(JsonRpc.hasValidId(json("{\"id\": \"abc\"}"))).isTrue();
		assertThat(JsonRpc.hasValidId(json("{\"id\": 1.0}"))).isTrue();
		assertThat(JsonRpc.hasValidId(json("{\"id\": 1.5}"))).isFalse();
		assertThat(JsonRpc.hasValidId(json("{\"id\": null}"))).isFalse();
		assertThat(JsonRpc.hasValidId(json("{\"id\": true}"))).isFalse();
		assertThat(JsonRpc.hasValidId(json("{\"id\": {}}"))).isFalse();
		assertThat(JsonRpc.hasValidId(json("{}"))).isFalse();
	}

	@Test
	public void accessors() {
		JsonObject msg = json("{\"jsonrpc\": \"2.0\", \"id\": 1, \"method\": \"tools/call\", \"params\": {\"name\": \"echo\"}}");
		assertThat(JsonRpc.getMethod(msg)).isEqualTo("tools/call");
		assertThat(OIDFJSON.getString(JsonRpc.getParams(msg).get("name"))).isEqualTo("echo");
		assertThat(JsonRpc.getMethod(json("{\"method\": 5}"))).isNull();
		assertThat(JsonRpc.getParams(json("{\"params\": []}"))).isNull();
		assertThat(JsonRpc.getErrorCode(json("{\"error\": {\"code\": \"x\"}}"))).isNull();
		assertThat(JsonRpc.getMethod(null)).isNull();
	}

	@Test
	public void recognisedModernErrors() {
		assertThat(JsonRpc.isRecognisedModernError(-32020)).isTrue();
		assertThat(JsonRpc.isRecognisedModernError(-32022)).isTrue();
		assertThat(JsonRpc.isRecognisedModernError(-32601)).isTrue();
		assertThat(JsonRpc.isRecognisedModernError(-32700)).isFalse();
		assertThat(JsonRpc.isRecognisedModernError(null)).isFalse();
	}
}
