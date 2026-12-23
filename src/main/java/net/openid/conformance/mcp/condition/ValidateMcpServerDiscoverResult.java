package net.openid.conformance.mcp.condition;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

/**
 * MCP-VERS-protocol-version-negotiation: servers MUST implement `server/discover`; the result
 * carries `supportedVersions` (array of version strings) and `capabilities`. The version the suite
 * is pinned to (`mcp_protocol_version`) must be among the supported versions, otherwise no
 * further request can succeed. The server must advertise the tools capability for the tools
 * requests that follow (MCP-TOOLS-capabilities).
 */
public class ValidateMcpServerDiscoverResult extends AbstractCondition {

	@Override
	@PreEnvironment(required = "mcp_result", strings = "mcp_protocol_version")
	public Environment evaluate(Environment env) {
		JsonObject result = env.getObject("mcp_result");
		String version = env.getString("mcp_protocol_version");
		JsonElement supported = result.get("supportedVersions");
		if (supported == null || !supported.isJsonArray()) {
			throw error("server/discover result has no supportedVersions array", args("result", result));
		}
		JsonArray arr = supported.getAsJsonArray();
		boolean found = false;
		for (JsonElement e : arr) {
			if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
				throw error("supportedVersions contains a non-string entry", args("supportedVersions", arr));
			}
			if (OIDFJSON.getString(e).equals(version)) {
				found = true;
			}
		}
		if (!found) {
			throw error("The protocol revision this test is pinned to is not in the server's supportedVersions", args("requested", version, "supportedVersions", arr));
		}
		JsonElement capabilities = result.get("capabilities");
		if (capabilities == null || !capabilities.isJsonObject()) {
			throw error("server/discover result has no capabilities object", args("result", result));
		}
		if (!capabilities.getAsJsonObject().has("tools")) {
			throw error("Server does not advertise the tools capability; this test exercises tools/list and tools/call", args("capabilities", capabilities));
		}
		logSuccess("server/discover result lists the pinned protocol revision and the tools capability", args("supportedVersions", arr, "capabilities", capabilities));
		return env;
	}
}
