package net.openid.conformance.mcp.condition;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.mcp.McpConstants;
import net.openid.conformance.testmodule.Environment;

/**
 * MCP-VERS-protocol-version-negotiation: "If the server does not implement the requested version
 * (whether the version is unknown to the server, or is a known version the server has chosen not
 * to support), it MUST respond with an UnsupportedProtocolVersionError listing the versions it
 * does support" - code -32022 with `data.supported` and `data.requested`; on HTTP the status is
 * 400 (MCP-HTTP-protocol-version-header).
 *
 * The suite's server supports exactly the revision selected by the variant, held in
 * `mcp_supported_protocol_versions` (space separated).
 */
public class EnsureMcpRequestProtocolVersionIsSupported extends AbstractMcpRequestCheck {

	@Override
	@PreEnvironment(strings = {"mcp_request_protocol_version", "mcp_supported_protocol_versions"})
	public Environment evaluate(Environment env) {
		String requested = env.getString("mcp_request_protocol_version");
		String[] supported = env.getString("mcp_supported_protocol_versions").split(" ");
		JsonArray supportedArray = new JsonArray();
		for (String s : supported) {
			supportedArray.add(s);
			if (s.equals(requested)) {
				logSuccess("Requested protocol version is supported", args("requested", requested, "supported", supportedArray));
				return env;
			}
		}
		JsonObject data = new JsonObject();
		data.add("supported", supportedArray);
		data.addProperty("requested", requested);
		JsonObject error = new JsonObject();
		error.addProperty("http_status", 400);
		error.addProperty("code", McpConstants.ERROR_UNSUPPORTED_PROTOCOL_VERSION);
		error.addProperty("message", "Unsupported protocol version");
		error.add("data", data);
		env.putObject(ERROR_KEY, error);
		throw error("Requested protocol version is not one this server supports", args("requested", requested, "supported", supportedArray));
	}
}
