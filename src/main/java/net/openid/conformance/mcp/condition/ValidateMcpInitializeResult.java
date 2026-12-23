package net.openid.conformance.mcp.condition;

import com.google.common.base.Strings;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.mcp.McpConstants;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

/**
 * MCP-LEGACY-LIFECYCLE-initialization: "The server MUST respond with its own capabilities and
 * information"; "If the server supports the requested protocol version, it MUST respond with the
 * same version. Otherwise, the server MUST respond with another protocol version it supports."
 * The suite only speaks the pinned revision, so any other version ends the test.
 * MCP-LEGACY-HTTP-session-management: a server MAY return `Mcp-Session-Id` on the initialize
 * response; if it does, the client MUST include it on all subsequent requests (stored as
 * `mcp_session_id`).
 */
public class ValidateMcpInitializeResult extends AbstractCondition {

	@Override
	@PreEnvironment(required = {"mcp_result", CallMcpEndpoint.RESPONSE_KEY}, strings = "mcp_protocol_version")
	public Environment evaluate(Environment env) {
		JsonObject result = env.getObject("mcp_result");
		String requested = env.getString("mcp_protocol_version");
		JsonElement version = result.get("protocolVersion");
		if (version == null || !version.isJsonPrimitive() || !version.getAsJsonPrimitive().isString()) {
			throw error("initialize result has no string protocolVersion", args("result", result));
		}
		if (!requested.equals(OIDFJSON.getString(version))) {
			throw error("Server responded with a different protocol version than requested; this test only speaks the pinned revision",
				args("requested", requested, "protocolVersion", version));
		}
		JsonElement capabilities = result.get("capabilities");
		if (capabilities == null || !capabilities.isJsonObject()) {
			throw error("initialize result has no capabilities object", args("result", result));
		}
		if (!capabilities.getAsJsonObject().has("tools")) {
			throw error("Server does not advertise the tools capability; this test exercises tools/list and tools/call", args("capabilities", capabilities));
		}
		JsonElement serverInfo = result.get("serverInfo");
		if (serverInfo == null || !serverInfo.isJsonObject()) {
			throw error("initialize result has no serverInfo object", args("result", result));
		}
		String sessionId = env.getString(CallMcpEndpoint.RESPONSE_KEY, "headers." + McpConstants.HEADER_SESSION_ID);
		if (!Strings.isNullOrEmpty(sessionId)) {
			env.putString("mcp_session_id", sessionId);
		}
		logSuccess("initialize result carries the requested protocol version, the tools capability and serverInfo",
			args("protocolVersion", version, "capabilities", capabilities, "serverInfo", serverInfo, "mcp_session_id", sessionId));
		return env;
	}
}
