package net.openid.conformance.condition.as;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

import java.util.ArrayList;
import java.util.List;

/**
 * RECCo Security Profile: the request object sent to PAR must carry response_type, client_id,
 * redirect_uri, scope, state, code_challenge, code_challenge_method (S256) and authorization_details.
 */
public class RECCoEnsureRequestObjectContainsRequiredClaims extends AbstractCondition {

	private static final List<String> REQUIRED = List.of(
		"response_type", "client_id", "redirect_uri", "scope", "state",
		"code_challenge", "code_challenge_method", "authorization_details");

	@Override
	@PreEnvironment(required = "authorization_request_object")
	public Environment evaluate(Environment env) {
		JsonElement claimsEl = env.getElementFromObject("authorization_request_object", "claims");
		if (claimsEl == null || !claimsEl.isJsonObject()) {
			throw error("Request object has no claims");
		}
		JsonObject claims = claimsEl.getAsJsonObject();

		List<String> missing = new ArrayList<>();
		for (String claim : REQUIRED) {
			if (!claims.has(claim) || claims.get(claim).isJsonNull()) {
				missing.add(claim);
			}
		}
		if (!missing.isEmpty()) {
			throw error("Request object is missing claims required by the RECCo Security Profile",
				args("missing", missing, "required", REQUIRED));
		}

		JsonElement method = claims.get("code_challenge_method");
		if (!method.isJsonPrimitive() || !"S256".equals(OIDFJSON.getString(method))) {
			throw error("Request object code_challenge_method must be S256", args("code_challenge_method", method));
		}

		JsonElement authorizationDetails = claims.get("authorization_details");
		if (!authorizationDetails.isJsonArray() || authorizationDetails.getAsJsonArray().size() == 0) {
			throw error("Request object authorization_details must be a non-empty array", args("authorization_details", authorizationDetails));
		}

		logSuccess("Request object contains all claims required by the RECCo Security Profile", args("required", REQUIRED));
		return env;
	}
}
