package net.openid.conformance.mcp;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.openid.conformance.testmodule.OIDFJSON;

import java.math.BigDecimal;

/**
 * Minimal JSON-RPC 2.0 message helpers for the suite's thin MCP implementation
 * (basic/index#messages). Deliberately not a full JSON-RPC library: MCP over Streamable HTTP
 * carries exactly one request or notification per POST and one response per reply.
 */
public final class JsonRpc {

	private JsonRpc() {
	}

	public static final String VERSION = "2.0";

	public static JsonObject request(JsonElement id, String method, JsonObject params) {
		JsonObject o = new JsonObject();
		o.addProperty("jsonrpc", VERSION);
		o.add("id", id);
		o.addProperty("method", method);
		if (params != null) {
			o.add("params", params);
		}
		return o;
	}

	public static JsonObject notification(String method, JsonObject params) {
		JsonObject o = new JsonObject();
		o.addProperty("jsonrpc", VERSION);
		o.addProperty("method", method);
		if (params != null) {
			o.add("params", params);
		}
		return o;
	}

	public static JsonObject result(JsonElement id, JsonObject result) {
		JsonObject o = new JsonObject();
		o.addProperty("jsonrpc", VERSION);
		o.add("id", id == null ? JsonNull.INSTANCE : id);
		o.add("result", result);
		return o;
	}

	/**
	 * @param id the request id, or null for an id-less error response (permitted for HTTP-level
	 *           rejections, see basic/transports/streamable-http#security-endpoint)
	 */
	public static JsonObject error(JsonElement id, int code, String message, JsonObject data) {
		JsonObject error = new JsonObject();
		error.addProperty("code", code);
		error.addProperty("message", message);
		if (data != null) {
			error.add("data", data);
		}
		JsonObject o = new JsonObject();
		o.addProperty("jsonrpc", VERSION);
		if (id != null) {
			o.add("id", id);
		}
		o.add("error", error);
		return o;
	}

	/** True when the body is a JSON-RPC request: has a method and a non-null id (basic/index#requests). */
	public static boolean isRequest(JsonObject message) {
		return message != null && message.has("method") && hasId(message);
	}

	/** True when the body is a JSON-RPC notification: has a method and no id (basic/index#notifications). */
	public static boolean isNotification(JsonObject message) {
		return message != null && message.has("method") && !message.has("id");
	}

	/** True when the body is a JSON-RPC response (result or error) rather than a request. */
	public static boolean isResponse(JsonObject message) {
		return message != null && !message.has("method") && (message.has("result") || message.has("error"));
	}

	/** Requests MUST carry an id that is a string or integer and MUST NOT be null (basic/index#requests). */
	public static boolean hasValidId(JsonObject message) {
		if (!hasId(message)) {
			return false;
		}
		JsonElement id = message.get("id");
		if (!id.isJsonPrimitive()) {
			return false;
		}
		JsonPrimitive p = id.getAsJsonPrimitive();
		if (p.isString()) {
			return true;
		}
		if (p.isNumber()) {
			// integers only; reject fractional ids (isNumber() checked above, so no implicit conversion)
			return new BigDecimal(OIDFJSON.getNumber(p).toString()).stripTrailingZeros().scale() <= 0;
		}
		return false;
	}

	private static boolean hasId(JsonObject message) {
		return message.has("id") && !message.get("id").isJsonNull();
	}

	public static String getMethod(JsonObject message) {
		JsonElement m = message == null ? null : message.get("method");
		return m != null && m.isJsonPrimitive() && m.getAsJsonPrimitive().isString() ? OIDFJSON.getString(m) : null;
	}

	public static JsonObject getParams(JsonObject message) {
		JsonElement p = message == null ? null : message.get("params");
		return p != null && p.isJsonObject() ? p.getAsJsonObject() : null;
	}

	/** Returns the error code of a JSON-RPC error response, or null if the message is not an error. */
	public static Integer getErrorCode(JsonObject message) {
		if (message == null || !message.has("error") || !message.get("error").isJsonObject()) {
			return null;
		}
		JsonElement code = message.getAsJsonObject("error").get("code");
		if (code == null || !code.isJsonPrimitive() || !code.getAsJsonPrimitive().isNumber()) {
			return null;
		}
		return OIDFJSON.getInt(code);
	}

	/**
	 * The error codes a modern (2026-07-28+) server uses to reject a request at the HTTP layer; a
	 * client that sees one of these in a 400/404 body MUST NOT fall back to the legacy handshake
	 * (basic/transports/streamable-http#backward-compatibility).
	 */
	public static boolean isRecognisedModernError(Integer code) {
		return code != null && (code == McpConstants.ERROR_HEADER_MISMATCH
			|| code == McpConstants.ERROR_MISSING_CLIENT_CAPABILITY
			|| code == McpConstants.ERROR_UNSUPPORTED_PROTOCOL_VERSION
			|| code == McpConstants.ERROR_METHOD_NOT_FOUND);
	}
}
