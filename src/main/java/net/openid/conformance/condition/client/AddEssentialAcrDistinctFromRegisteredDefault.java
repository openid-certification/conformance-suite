package net.openid.conformance.condition.client;

import com.google.gson.JsonElement;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;

public class AddEssentialAcrDistinctFromRegisteredDefault extends AbstractAddClaimToAuthorizationEndpointRequest {
	@Override
	@PreEnvironment(required = { "client", "dynamic_registration_request", "authorization_endpoint_request" }, strings = "requested_acr")
	@PostEnvironment(required = "authorization_endpoint_request")
	public Environment evaluate(Environment env) {
		JsonElement expected = env.getElementFromObject("dynamic_registration_request", "default_acr_values");
		JsonElement registered = env.getElementFromObject("client", "default_acr_values");
		if (!expected.equals(registered)) {
			throw error("Precedence was not tested. The provider registered a different default ACR. Configure it to accept the requested default and rerun.",
				args("requested_default", expected, "registered_default", registered));
		}
		return addClaim(env, LocationToRequestClaim.ID_TOKEN, "acr", env.getString("requested_acr"), true);
	}
}
