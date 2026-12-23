package net.openid.conformance.mcp.condition;

import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;

/**
 * MCP-AUTHZ-resource-parameter-implementation: the RFC 8707 `resource` parameter "MUST be included
 * in both authorization requests and token requests".
 */
public class AddResourceToTokenEndpointRequest extends AbstractCondition {

	@Override
	@PreEnvironment(required = "token_endpoint_request_form_parameters", strings = "mcp_endpoint_url")
	@PostEnvironment(required = "token_endpoint_request_form_parameters")
	public Environment evaluate(Environment env) {
		JsonObject form = env.getObject("token_endpoint_request_form_parameters");
		String resource = env.getString("mcp_endpoint_url");
		form.addProperty("resource", resource);
		env.putObject("token_endpoint_request_form_parameters", form);
		logSuccess("Added resource parameter to token endpoint request", args("resource", resource));
		return env;
	}
}
