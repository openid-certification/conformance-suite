package net.openid.conformance.mcp.condition;

import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;

/**
 * MCP-AUTHZ-resource-parameter-implementation: "MCP clients MUST implement Resource Indicators
 * for OAuth 2.0 as defined in RFC 8707 ... MUST be included in both authorization requests and
 * token requests" using the canonical URI of the MCP server (`mcp_endpoint_url`).
 */
public class AddResourceToAuthorizationEndpointRequest extends AbstractCondition {

	@Override
	@PreEnvironment(required = "authorization_endpoint_request", strings = "mcp_endpoint_url")
	@PostEnvironment(required = "authorization_endpoint_request")
	public Environment evaluate(Environment env) {
		JsonObject request = env.getObject("authorization_endpoint_request");
		String resource = env.getString("mcp_endpoint_url");
		request.addProperty("resource", resource);
		env.putObject("authorization_endpoint_request", request);
		logSuccess("Added resource parameter to authorization endpoint request", args("resource", resource, "authorization_endpoint_request", request));
		return env;
	}
}
