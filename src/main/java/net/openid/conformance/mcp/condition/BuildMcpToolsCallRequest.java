package net.openid.conformance.mcp.condition;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.mcp.McpConstants;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

import java.util.Map;

/**
 * MCP-TOOLS-calling-tools: `tools/call` with `name` and `arguments`. The tool name comes from the
 * string `mcp_tool_name` (set from the tools/list result). The arguments are built from the tool's
 * `inputSchema` (object `mcp_tool`, when present): every property named in `required` gets a
 * fabricated value of its declared type, so the call passes the server's argument validation
 * whatever the tool happens to call its parameter.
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
		params.add("arguments", argumentsFor(env.containsObject("mcp_tool") ? env.getObject("mcp_tool") : null));
		return params;
	}

	/** Visible for testing. */
	static JsonObject argumentsFor(JsonObject tool) {
		JsonObject arguments = new JsonObject();
		JsonElement schemaEl = tool == null ? null : tool.get("inputSchema");
		if (schemaEl == null || !schemaEl.isJsonObject()) {
			// nothing to go on; the historical single-argument shape
			arguments.addProperty("text", TEST_ARGUMENT);
			return arguments;
		}
		JsonObject schema = schemaEl.getAsJsonObject();
		JsonElement propsEl = schema.get("properties");
		JsonObject props = propsEl != null && propsEl.isJsonObject() ? propsEl.getAsJsonObject() : new JsonObject();
		JsonElement requiredEl = schema.get("required");
		if (requiredEl != null && requiredEl.isJsonArray()) {
			for (JsonElement r : requiredEl.getAsJsonArray()) {
				if (OIDFJSON.isString(r)) {
					String name = OIDFJSON.getString(r);
					JsonElement prop = props.get(name);
					arguments.add(name, sampleValue(prop != null && prop.isJsonObject() ? prop.getAsJsonObject() : new JsonObject()));
				}
			}
		}
		if (arguments.isEmpty()) {
			// no required list: fill the first string property, if any, so an echo-style tool has input
			for (Map.Entry<String, JsonElement> e : props.entrySet()) {
				JsonObject prop = e.getValue().isJsonObject() ? e.getValue().getAsJsonObject() : new JsonObject();
				if ("string".equals(typeOf(prop))) {
					arguments.add(e.getKey(), sampleValue(prop));
					break;
				}
			}
		}
		return arguments;
	}

	private static String typeOf(JsonObject prop) {
		JsonElement type = prop.get("type");
		if (type == null) {
			return "string";
		}
		if (type.isJsonArray() && !type.getAsJsonArray().isEmpty()) {
			type = type.getAsJsonArray().get(0);
		}
		return OIDFJSON.isString(type) ? OIDFJSON.getString(type) : "string";
	}

	private static JsonElement sampleValue(JsonObject prop) {
		JsonElement enumEl = prop.get("enum");
		if (enumEl != null && enumEl.isJsonArray() && !enumEl.getAsJsonArray().isEmpty()) {
			return enumEl.getAsJsonArray().get(0);
		}
		return switch (typeOf(prop)) {
			case "integer", "number" -> new JsonPrimitive(1);
			case "boolean" -> new JsonPrimitive(true);
			case "array" -> new JsonArray();
			case "object" -> new JsonObject();
			default -> new JsonPrimitive(TEST_ARGUMENT);
		};
	}
}
