package net.openid.conformance.mcp.condition;

import com.google.common.base.Strings;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.mcp.JsonRpc;
import net.openid.conformance.mcp.McpConstants;
import net.openid.conformance.testmodule.Environment;

/**
 * Legacy (≤ 2025-11-25) transport version header.
 *
 * MCP-LEGACY-HTTP-protocol-version-header: "the client MUST include the MCP-Protocol-Version
 * HTTP header on all subsequent requests to the MCP server" (i.e. after initialize). "If the
 * server does not receive an MCP-Protocol-Version header, and has no other way to identify the
 * version ... the server SHOULD assume protocol version 2025-03-26. If the server receives a
 * request with an invalid or unsupported MCP-Protocol-Version, it MUST respond with 400 Bad Request."
 *
 * The header is not required on `initialize` itself (the version is in the body). On other
 * requests the suite reports a missing header at the configured severity and, as the spec
 * permits, continues with the assumed version.
 */
public class EnsureMcpLegacyProtocolVersionHeader extends AbstractMcpRequestCheck {

	@Override
	@PreEnvironment(required = {"incoming_request", "mcp_request"}, strings = "mcp_supported_protocol_versions")
	@PostEnvironment(strings = "mcp_request_protocol_version")
	public Environment evaluate(Environment env) {
		String header = env.getString("incoming_request", "headers." + McpConstants.HEADER_PROTOCOL_VERSION);
		String method = JsonRpc.getMethod(env.getObject("mcp_request"));
		String[] supported = env.getString("mcp_supported_protocol_versions").split(" ");

		if (Strings.isNullOrEmpty(header)) {
			if (McpConstants.METHOD_INITIALIZE.equals(method)) {
				env.putString("mcp_request_protocol_version", env.getString("mcp_request", "params.protocolVersion"));
				logSuccess("initialize request; the protocol version is taken from the body, no header required");
				return env;
			}
			env.putString("mcp_request_protocol_version", McpConstants.LEGACY_ASSUMED_PROTOCOL_VERSION);
			throw error("MCP-Protocol-Version header is missing from a post-initialization request; the server will assume "
				+ McpConstants.LEGACY_ASSUMED_PROTOCOL_VERSION + " as the specification permits", args("method", method));
		}
		for (String s : supported) {
			if (s.equals(header)) {
				env.putString("mcp_request_protocol_version", header);
				logSuccess("MCP-Protocol-Version header carries a supported version", args("mcp_protocol_version", header));
				return env;
			}
		}
		env.putString("mcp_request_protocol_version", header);
		throw reject(env, 400, McpConstants.ERROR_INVALID_REQUEST, "MCP-Protocol-Version header is not a version this server supports",
			args("mcp_protocol_version", header, "supported", String.join(" ", supported)));
	}
}
