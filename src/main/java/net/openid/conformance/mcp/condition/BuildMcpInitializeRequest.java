package net.openid.conformance.mcp.condition;

import com.google.gson.JsonObject;
import net.openid.conformance.mcp.McpConstants;
import net.openid.conformance.testmodule.Environment;

/**
 * MCP-LEGACY-LIFECYCLE-initialization: "The client MUST initiate this phase by sending an
 * initialize request containing: protocol version supported, client capabilities, client
 * implementation information."
 */
public class BuildMcpInitializeRequest extends AbstractBuildMcpRequest {
	@Override
	protected String method() {
		return McpConstants.METHOD_INITIALIZE;
	}

	@Override
	protected JsonObject params(Environment env) {
		JsonObject params = new JsonObject();
		params.addProperty("protocolVersion", env.getString("mcp_protocol_version"));
		params.add("capabilities", new JsonObject());
		params.add("clientInfo", clientInfo());
		return params;
	}
}
