package net.openid.conformance.mcp.condition;

import com.google.gson.JsonObject;
import net.openid.conformance.mcp.McpConstants;
import net.openid.conformance.testmodule.Environment;

/** MCP-TOOLS-listing-tools: `tools/list` request. */
public class BuildMcpToolsListRequest extends AbstractBuildMcpRequest {
	@Override
	protected String method() {
		return McpConstants.METHOD_TOOLS_LIST;
	}

	@Override
	protected JsonObject params(Environment env) {
		return null;
	}
}
