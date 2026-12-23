package net.openid.conformance.mcp.condition;

import com.google.gson.JsonObject;
import net.openid.conformance.mcp.McpConstants;
import net.openid.conformance.testmodule.Environment;

/**
 * MCP-LEGACY-LIFECYCLE-initialization: "After successful initialization, the client MUST send an
 * initialized notification to indicate it is ready to begin normal operations."
 */
public class BuildMcpInitializedNotification extends AbstractBuildMcpRequest {
	@Override
	protected String method() {
		return McpConstants.METHOD_INITIALIZED;
	}

	@Override
	protected JsonObject params(Environment env) {
		return null;
	}

	@Override
	protected boolean isNotification() {
		return true;
	}
}
