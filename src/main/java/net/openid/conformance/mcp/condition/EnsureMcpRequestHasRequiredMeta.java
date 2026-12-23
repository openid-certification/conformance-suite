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
 * MCP-BASIC-_meta, per-request protocol fields: `io.modelcontextprotocol/protocolVersion` (string)
 * and `io.modelcontextprotocol/clientCapabilities` (object) "MUST be included on every request. A
 * request missing any required field is malformed; the server MUST reject it with JSON-RPC error
 * code -32602 (Invalid params). On HTTP, the response status MUST be 400 Bad Request."
 * `io.modelcontextprotocol/clientInfo` is only SHOULD; its absence is logged, not failed.
 *
 * Stores the declared version as `mcp_request_protocol_version`.
 */
public class EnsureMcpRequestHasRequiredMeta extends AbstractMcpRequestCheck {

	@Override
	@PreEnvironment(required = "mcp_request")
	@PostEnvironment(strings = "mcp_request_protocol_version")
	public Environment evaluate(Environment env) {
		JsonObject message = env.getObject("mcp_request");
		JsonObject params = JsonRpc.getParams(message);
		JsonElement metaEl = params == null ? null : params.get("_meta");
		if (metaEl == null || !metaEl.isJsonObject()) {
			throw reject(env, 400, McpConstants.ERROR_INVALID_PARAMS,
				"Request params have no _meta object; 2026-07-28 requests must carry per-request protocol metadata",
				args("params", params));
		}
		JsonObject meta = metaEl.getAsJsonObject();
		JsonElement version = meta.get(McpConstants.META_PROTOCOL_VERSION);
		if (version == null || !version.isJsonPrimitive() || !version.getAsJsonPrimitive().isString()) {
			throw reject(env, 400, McpConstants.ERROR_INVALID_PARAMS,
				"_meta is missing the required string " + McpConstants.META_PROTOCOL_VERSION, args("_meta", meta));
		}
		JsonElement capabilities = meta.get(McpConstants.META_CLIENT_CAPABILITIES);
		if (capabilities == null || !capabilities.isJsonObject()) {
			throw reject(env, 400, McpConstants.ERROR_INVALID_PARAMS,
				"_meta is missing the required object " + McpConstants.META_CLIENT_CAPABILITIES, args("_meta", meta));
		}
		env.putString("mcp_request_protocol_version", OIDFJSON.getString(version));
		JsonElement clientInfo = meta.get(McpConstants.META_CLIENT_INFO);
		if (clientInfo == null) {
			log("Request _meta has no " + McpConstants.META_CLIENT_INFO + "; the specification says clients SHOULD include it", args("_meta", meta));
		}
		logSuccess("Request _meta carries the required per-request protocol fields",
			args("protocol_version", OIDFJSON.getString(version), "client_capabilities", capabilities, "client_info", clientInfo));
		return env;
	}
}
