package net.openid.conformance.mcp.condition;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.mcp.JsonRpc;
import net.openid.conformance.mcp.McpConstants;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

/**
 * Checks the POST body is a single JSON-RPC 2.0 request or notification and stores it as
 * `mcp_request`.
 *
 * MCP-HTTP-sending-messages item 4: "The body of the HTTP POST MUST be a single JSON-RPC request
 * or notification. The client MUST NOT send JSON-RPC responses."
 * MCP-BASIC-requests: requests MUST include a string or integer ID, and the ID MUST NOT be null.
 */
public class ExtractMcpJsonRpcMessage extends AbstractMcpRequestCheck {

	@Override
	@PreEnvironment(required = "incoming_request")
	@PostEnvironment(required = "mcp_request", strings = "mcp_request_method")
	public Environment evaluate(Environment env) {
		if (env.getString("incoming_request", "body_json_parse_error") != null) {
			throw reject(env, 400, McpConstants.ERROR_PARSE, "Request body is not valid JSON",
				args("parse_error", env.getString("incoming_request", "body_json_parse_error"),
					"body", env.getString("incoming_request", "body")));
		}
		JsonElement body = env.getElementFromObject("incoming_request", "body_json");
		if (body == null) {
			throw reject(env, 400, McpConstants.ERROR_INVALID_REQUEST, "Request has no JSON body; the Content-Type must be application/json and the body a JSON-RPC message",
				args("content_type", env.getString("incoming_request", "headers.content-type"),
					"body", env.getString("incoming_request", "body")));
		}
		if (body.isJsonArray()) {
			throw reject(env, 400, McpConstants.ERROR_INVALID_REQUEST, "Request body is a JSON array; batching is not part of MCP and the body must be a single JSON-RPC message",
				args("body", body));
		}
		if (!body.isJsonObject()) {
			throw reject(env, 400, McpConstants.ERROR_INVALID_REQUEST, "Request body is not a JSON object", args("body", body));
		}
		JsonObject message = body.getAsJsonObject();
		JsonElement jsonrpc = message.get("jsonrpc");
		if (!OIDFJSON.isString(jsonrpc) || !JsonRpc.VERSION.equals(OIDFJSON.getString(jsonrpc))) {
			throw reject(env, 400, McpConstants.ERROR_INVALID_REQUEST, "JSON-RPC message does not have \"jsonrpc\": \"2.0\"", args("body", message));
		}
		if (JsonRpc.isResponse(message)) {
			throw reject(env, 400, McpConstants.ERROR_INVALID_REQUEST, "Body is a JSON-RPC response; clients must not send responses to the MCP endpoint", args("body", message));
		}
		String method = JsonRpc.getMethod(message);
		if (method == null) {
			throw reject(env, 400, McpConstants.ERROR_INVALID_REQUEST, "JSON-RPC message has no string 'method'", args("body", message));
		}
		if (message.has("id") && !JsonRpc.hasValidId(message)) {
			throw reject(env, 400, McpConstants.ERROR_INVALID_REQUEST, "JSON-RPC request id must be a string or an integer and must not be null", args("id", message.get("id")));
		}
		if (message.has("params") && !message.get("params").isJsonObject()) {
			throw reject(env, 400, McpConstants.ERROR_INVALID_REQUEST, "JSON-RPC 'params', when present, must be an object", args("params", message.get("params")));
		}

		env.putObject("mcp_request", message);
		env.putString("mcp_request_method", method);
		logSuccess("Request body is a single JSON-RPC 2.0 " + (JsonRpc.isRequest(message) ? "request" : "notification"),
			args("method", method, "id", message.get("id")));
		return env;
	}
}
