package net.openid.conformance.mcp.condition;

import com.google.gson.JsonElement;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.condition.as.CreateEffectiveAuthorizationRequestParameters;
import net.openid.conformance.testmodule.Environment;

/**
 * MCP-AUTHZ-resource-parameter-implementation, authorization request side. Reads the effective
 * authorization request parameters built by {@link CreateEffectiveAuthorizationRequestParameters}.
 */
public class EnsureMcpAuthorizationRequestContainsResource extends AbstractEnsureMcpResourceParameter {

	@Override
	@PreEnvironment(required = CreateEffectiveAuthorizationRequestParameters.ENV_KEY, strings = "mcp_endpoint_url")
	public Environment evaluate(Environment env) {
		return super.evaluate(env);
	}

	@Override
	protected JsonElement getResourceParameter(Environment env) {
		return env.getElementFromObject(CreateEffectiveAuthorizationRequestParameters.ENV_KEY, "resource");
	}

	@Override
	protected String requestDescription() {
		return "authorization request";
	}
}
