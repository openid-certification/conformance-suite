package net.openid.conformance.mcp.condition;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.mcp.McpConstants;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

/**
 * Checks the HTTP response to a JSON-RPC request and extracts `result` into `mcp_result`.
 *
 * MCP-HTTP-sending-messages: a request gets `Content-Type: application/json` or `text/event-stream`
 * (the SSE case is unwrapped by {@link CallMcpEndpoint}).
 * MCP-BASIC-responses: "Result responses MUST include the same ID as the request"; "MUST include a
 * result field"; for 2026-07-28 "The result MUST include a resultType field"; "A resultType of any
 * value unrecognized by the client MUST be considered invalid"; for earlier revisions "clients MUST
 * treat an absent resultType as complete".
 * MCP-BASIC-_meta: results "SHOULD include `io.modelcontextprotocol/serverInfo`" (modern only; logged).
 */
public class ValidateMcpJsonRpcResponse extends AbstractCondition {

	@Override
	@PreEnvironment(required = {CallMcpEndpoint.RESPONSE_KEY, "mcp_outgoing_request"}, strings = "mcp_protocol_version")
	@PostEnvironment(required = "mcp_result")
	public Environment evaluate(Environment env) {
		JsonObject response = env.getObject(CallMcpEndpoint.RESPONSE_KEY);
		JsonObject request = env.getObject("mcp_outgoing_request");
		boolean modern = McpConstants.DEFAULT_PROTOCOL_VERSION.compareTo(env.getString("mcp_protocol_version")) <= 0;

		Integer status = env.getInteger(CallMcpEndpoint.RESPONSE_KEY, "status");
		JsonElement bodyJson = response.get("body_json");
		if (status == null || status != 200) {
			throw error("MCP server did not answer the JSON-RPC request with HTTP 200", args("status", status, "body", response.get("body"), "body_json", bodyJson));
		}
		if (bodyJson == null || !bodyJson.isJsonObject()) {
			throw error("MCP response body is not a JSON-RPC message object", args("body", response.get("body"), "parse_error", response.get("body_json_parse_error")));
		}
		JsonObject message = bodyJson.getAsJsonObject();
		JsonElement jsonrpc = message.get("jsonrpc");
		if (!OIDFJSON.isString(jsonrpc) || !"2.0".equals(OIDFJSON.getString(jsonrpc))) {
			throw error("Response does not declare jsonrpc \"2.0\"", args("response", message));
		}
		if (message.has("error")) {
			throw error("MCP server returned a JSON-RPC error", args("error", message.get("error"), "request", request));
		}
		JsonElement id = message.get("id");
		if (id == null || !id.equals(request.get("id"))) {
			throw error("Response id does not match the request id", args("response_id", id, "request_id", request.get("id")));
		}
		JsonElement result = message.get("result");
		if (result == null || !result.isJsonObject()) {
			throw error("Response has no result object", args("response", message));
		}
		JsonObject resultObj = result.getAsJsonObject();
		JsonElement resultType = resultObj.get("resultType");
		if (resultType == null) {
			if (modern) {
				throw error("result has no resultType; 2026-07-28 results must include it", args("result", resultObj));
			}
			log("result has no resultType (treated as \"complete\", as the specification requires for earlier revisions)");
		} else {
			if (!resultType.isJsonPrimitive() || !resultType.getAsJsonPrimitive().isString()) {
				throw error("resultType is not a string", args("result", resultObj));
			}
			if (!McpConstants.RESULT_TYPE_COMPLETE.equals(OIDFJSON.getString(resultType))) {
				throw error("resultType is not \"complete\"; this test does not negotiate any other result type, so the value is invalid for this client",
					args("resultType", resultType, "result", resultObj));
			}
		}
		if (modern) {
			JsonElement meta = resultObj.get("_meta");
			if (meta == null || !meta.isJsonObject() || !meta.getAsJsonObject().has(McpConstants.META_SERVER_INFO)) {
				log("result._meta has no " + McpConstants.META_SERVER_INFO + "; the specification says servers SHOULD include it", args("result", resultObj));
			}
		}
		env.putObject("mcp_result", resultObj);
		logSuccess("MCP server returned a well-formed JSON-RPC result", args("result", resultObj, "status", status));
		return env;
	}
}
