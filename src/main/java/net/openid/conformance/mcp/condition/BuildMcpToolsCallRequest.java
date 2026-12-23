package net.openid.conformance.mcp.condition;

import com.google.gson.JsonObject;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.mcp.McpConstants;
import net.openid.conformance.testmodule.Environment;

/**
 * MCP-TOOLS-calling-tools: `tools/call` with `name` and `arguments`. The tool name comes from the
 * string `mcp_tool_name` (set from the tools/list result) and the single argument is fabricated
 * test data.
 */
public class BuildMcpToolsCallRequest extends AbstractBuildMcpRequest {

	public static final String TEST_ARGUMENT = "conformance suite test input";

	@Override
	@PreEnvironment(strings = {"mcp_protocol_version", "mcp_tool_name"})
	public Environment evaluate(Environment env) {
		return super.evaluate(env);
	}

	@Override
	protected String method() {
		return McpConstants.METHOD_TOOLS_CALL;
	}

	@Override
	protected JsonObject params(Environment env) {
		JsonObject params = new JsonObject();
		params.addProperty("name", env.getString("mcp_tool_name"));
		JsonObject arguments = new JsonObject();
		arguments.addProperty("text", TEST_ARGUMENT);
		params.add("arguments", arguments);
		return params;
	}
}
