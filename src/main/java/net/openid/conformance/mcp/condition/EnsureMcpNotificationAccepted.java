package net.openid.conformance.mcp.condition;

import com.google.gson.JsonElement;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

/**
 * MCP-LEGACY-HTTP-sending-messages-to-the-server / MCP-HTTP-sending-messages: "If the input is a
 * JSON-RPC response or notification: If the server accepts the input, the server MUST return HTTP
 * status code 202 Accepted with no body."
 */
public class EnsureMcpNotificationAccepted extends AbstractCondition {

	@Override
	@PreEnvironment(required = CallMcpEndpoint.RESPONSE_KEY)
	public Environment evaluate(Environment env) {
		Integer status = env.getInteger(CallMcpEndpoint.RESPONSE_KEY, "status");
		// an empty response body is stored as JSON null by the HTTP client, not as an empty string
		JsonElement bodyElement = env.getElementFromObject(CallMcpEndpoint.RESPONSE_KEY, "body");
		String body = bodyElement == null || bodyElement.isJsonNull() ? null : OIDFJSON.getString(bodyElement);
		if (status == null || status != 202) {
			throw error("MCP server did not answer the notification with HTTP 202 Accepted", args("status", status, "body", body));
		}
		if (body != null && !body.isEmpty()) {
			throw error("MCP server answered the notification with 202 but included a body", args("body", body));
		}
		logSuccess("MCP server accepted the notification with HTTP 202 and no body");
		return env;
	}
}
