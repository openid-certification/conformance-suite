package net.openid.conformance.mcp.condition;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

/**
 * MCP-TOOLS-calling-tools / MCP-TOOLS-tool-result: the result has a `content` array of content
 * objects each with a `type`; `isError` (optional, default false) reports a tool execution error.
 * MCP-TOOLS-error-handling: "Tool execution errors [are] reported in tool results with isError: true".
 */
public class ValidateMcpToolsCallResult extends AbstractCondition {

	@Override
	@PreEnvironment(required = "mcp_result")
	public Environment evaluate(Environment env) {
		JsonObject result = env.getObject("mcp_result");
		JsonElement isError = result.get("isError");
		if (isError != null && isError.isJsonPrimitive() && isError.getAsJsonPrimitive().isBoolean() && OIDFJSON.getBoolean(isError)) {
			throw error("The tool reported an execution error (isError: true)", args("result", result));
		}
		JsonElement content = result.get("content");
		if (content == null || !content.isJsonArray()) {
			throw error("tools/call result has no content array", args("result", result));
		}
		JsonArray arr = content.getAsJsonArray();
		for (JsonElement c : arr) {
			if (!c.isJsonObject() || !c.getAsJsonObject().has("type") || !c.getAsJsonObject().get("type").isJsonPrimitive()) {
				throw error("content entry has no string type", args("content", arr));
			}
		}
		logSuccess("tools/call succeeded and returned well-formed content", args("content", arr));
		return env;
	}
}
