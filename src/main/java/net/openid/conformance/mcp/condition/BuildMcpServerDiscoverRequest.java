package net.openid.conformance.mcp.condition;

import com.google.gson.JsonObject;
import net.openid.conformance.mcp.McpConstants;
import net.openid.conformance.testmodule.Environment;

/** MCP-VERS-protocol-version-negotiation: clients MAY call `server/discover` before other requests. */
public class BuildMcpServerDiscoverRequest extends AbstractBuildMcpRequest {
	@Override
	protected String method() {
		return McpConstants.METHOD_SERVER_DISCOVER;
	}

	@Override
	protected JsonObject params(Environment env) {
		return null;
	}
}
