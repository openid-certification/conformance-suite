package net.openid.conformance.mcp.condition;

import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;

/**
 * MCP-AUTHZ-step-up-authorization-flow step 2: "Determine required scopes as outlined in Scope
 * Selection Strategy" — the challenge's scope is authoritative, so the step-up authorization request
 * asks for exactly the scope set the insufficient_scope challenge named.
 */
public class SetMcpScopeFromStepUpChallenge extends AbstractCondition {

	@Override
	@PreEnvironment(required = "authorization_endpoint_request", strings = CheckMcpResponseForInsufficientScope.SCOPE)
	@PostEnvironment(required = "authorization_endpoint_request")
	public Environment evaluate(Environment env) {
		String scope = env.getString(CheckMcpResponseForInsufficientScope.SCOPE);
		JsonObject request = env.getObject("authorization_endpoint_request");
		request.addProperty("scope", scope);
		env.putObject("authorization_endpoint_request", request);
		env.putString("mcp_requested_scope", scope);
		logSuccess("Set the scope for the step-up authorization request from the insufficient_scope challenge", args("scope", scope));
		return env;
	}
}
