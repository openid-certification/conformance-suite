package net.openid.conformance.mcp.condition;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

/**
 * MCP-TOOLS-listing-tools / MCP-TOOLS-tool: the result has a `tools` array; each tool has a
 * `name` (unique identifier) and `inputSchema` (JSON Schema object); `description` is optional.
 * Records the first tool's name as `mcp_tool_name` and the tool itself as `mcp_tool` for the
 * tools/call that follows.
 */
public class ValidateMcpToolsListResult extends AbstractCondition {

	@Override
	@PreEnvironment(required = "mcp_result")
	@PostEnvironment(required = "mcp_tool", strings = "mcp_tool_name")
	public Environment evaluate(Environment env) {
		JsonObject result = env.getObject("mcp_result");
		JsonElement tools = result.get("tools");
		if (tools == null || !tools.isJsonArray()) {
			throw error("tools/list result has no tools array", args("result", result));
		}
		JsonArray arr = tools.getAsJsonArray();
		if (arr.isEmpty()) {
			throw error("tools/list returned no tools; this test needs at least one tool to call", args("result", result));
		}
		for (JsonElement t : arr) {
			if (!t.isJsonObject()) {
				throw error("tools array contains a non-object entry", args("tools", arr));
			}
			JsonObject tool = t.getAsJsonObject();
			JsonElement name = tool.get("name");
			if (name == null || !name.isJsonPrimitive() || !name.getAsJsonPrimitive().isString() || OIDFJSON.getString(name).isEmpty()) {
				throw error("Tool has no string name", args("tool", tool));
			}
			JsonElement schema = tool.get("inputSchema");
			if (schema == null || !schema.isJsonObject()) {
				throw error("Tool has no inputSchema object", args("tool", tool));
			}
		}
		JsonObject firstTool = arr.get(0).getAsJsonObject();
		String first = OIDFJSON.getString(firstTool.get("name"));
		env.putString("mcp_tool_name", first);
		env.putObject("mcp_tool", firstTool);
		logSuccess("tools/list result is well-formed", args("tools", arr, "mcp_tool_name", first));
		return env;
	}
}
