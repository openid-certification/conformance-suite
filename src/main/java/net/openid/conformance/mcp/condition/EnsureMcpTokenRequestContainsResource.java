package net.openid.conformance.mcp.condition;

import com.google.gson.JsonElement;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;

/**
 * MCP-AUTHZ-resource-parameter-implementation, token request side. Expects `token_endpoint_request`
 * to be mapped to the incoming token request.
 */
public class EnsureMcpTokenRequestContainsResource extends AbstractEnsureMcpResourceParameter {

	@Override
	@PreEnvironment(required = "token_endpoint_request", strings = "mcp_endpoint_url")
	public Environment evaluate(Environment env) {
		return super.evaluate(env);
	}

	@Override
	protected JsonElement getResourceParameter(Environment env) {
		return env.getElementFromObject("token_endpoint_request", "body_form_params.resource");
	}

	@Override
	protected String requestDescription() {
		return "token request";
	}
}
