package net.openid.conformance.mcp.condition;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.mcp.JsonRpc;
import net.openid.conformance.mcp.McpConstants;
import net.openid.conformance.testmodule.Environment;

/**
 * Builds the JSON-RPC request the suite (as MCP client) sends next, stored as `mcp_outgoing_request`.
 *
 * For modern revisions (`mcp_protocol_version` 2026-07-28+) the params carry the per-request `_meta`
 * fields MCP-BASIC-_meta requires: `io.modelcontextprotocol/protocolVersion` and
 * `io.modelcontextprotocol/clientCapabilities`, plus the SHOULD field `io.modelcontextprotocol/clientInfo`.
 * Legacy revisions carry no `_meta`.
 *
 * Request ids are consecutive integers held in `mcp_request_id_counter`.
 */
public abstract class AbstractBuildMcpRequest extends AbstractCondition {

	protected abstract String method();

	/** Params excluding `_meta`; may return null. */
	protected abstract JsonObject params(Environment env);

	protected boolean isNotification() {
		return false;
	}

	public static JsonObject clientInfo() {
		JsonObject info = new JsonObject();
		info.addProperty("name", "OpenID Foundation conformance suite");
		info.addProperty("version", "test");
		return info;
	}

	@Override
	@PreEnvironment(strings = "mcp_protocol_version")
	@PostEnvironment(required = "mcp_outgoing_request")
	public Environment evaluate(Environment env) {
		String version = env.getString("mcp_protocol_version");
		boolean modern = McpConstants.DEFAULT_PROTOCOL_VERSION.compareTo(version) <= 0;

		JsonObject params = params(env);
		if (modern) {
			if (params == null) {
				params = new JsonObject();
			}
			JsonObject meta = new JsonObject();
			meta.addProperty(McpConstants.META_PROTOCOL_VERSION, version);
			meta.add(McpConstants.META_CLIENT_CAPABILITIES, new JsonObject());
			meta.add(McpConstants.META_CLIENT_INFO, clientInfo());
			params.add("_meta", meta);
		}

		JsonObject message;
		if (isNotification()) {
			message = JsonRpc.notification(method(), params);
		} else {
			Long counter = env.getLong("mcp_request_id_counter");
			long id = counter == null ? 1 : counter + 1;
			env.putLong("mcp_request_id_counter", id);
			message = JsonRpc.request(new JsonPrimitive(id), method(), params);
		}
		env.putObject("mcp_outgoing_request", message);
		logSuccess("Built MCP " + (isNotification() ? "notification" : "request"), args("method", method(), "message", message, "protocol_version", version, "modern", modern));
		return env;
	}
}
