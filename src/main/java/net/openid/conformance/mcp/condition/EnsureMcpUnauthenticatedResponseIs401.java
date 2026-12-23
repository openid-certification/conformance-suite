package net.openid.conformance.mcp.condition;

import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;

/**
 * MCP-AUTHZ-token-handling: "Invalid or expired tokens MUST receive an HTTP 401 response."
 * MCP-DISCOVERY-protected-resource-metadata-discovery-requirements: clients "respond appropriately
 * to HTTP 401 Unauthorized responses from the MCP server".
 *
 * Checked on the deliberately unauthenticated first request. A 200 means the server is not
 * protected at all and the authorization flow cannot be tested.
 */
public class EnsureMcpUnauthenticatedResponseIs401 extends AbstractCondition {

	@Override
	@PreEnvironment(required = CallMcpEndpoint.RESPONSE_KEY)
	public Environment evaluate(Environment env) {
		Integer status = env.getInteger(CallMcpEndpoint.RESPONSE_KEY, "status");
		if (status == null) {
			throw error("No HTTP status recorded for the MCP endpoint response");
		}
		if (status != 401) {
			throw error("The MCP server did not answer an unauthenticated request with HTTP 401", args("status", status));
		}
		logSuccess("The MCP server answered the unauthenticated request with HTTP 401");
		return env;
	}
}
