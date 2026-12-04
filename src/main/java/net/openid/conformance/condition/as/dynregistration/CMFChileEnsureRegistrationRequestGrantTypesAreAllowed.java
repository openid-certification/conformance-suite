package net.openid.conformance.condition.as.dynregistration;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

import java.util.Set;

/**
 * CMF DCR section 6 allows the authorization_code and refresh_token grant types; authorization_code is
 * required, as the client cannot otherwise use the authorization endpoint. A missing or malformed
 * grant_types is reported by CMFChileEnsureRegistrationRequestContainsMandatoryMetadata.
 */
public class CMFChileEnsureRegistrationRequestGrantTypesAreAllowed extends AbstractCondition {

	private static final String AUTHORIZATION_CODE = "authorization_code";

	private static final Set<String> ALLOWED = Set.of(AUTHORIZATION_CODE, "refresh_token");

	@Override
	@PreEnvironment(required = "dynamic_registration_request")
	public Environment evaluate(Environment env) {
		JsonElement grantTypes = env.getElementFromObject("dynamic_registration_request", "grant_types");
		if (grantTypes == null || !grantTypes.isJsonArray()) {
			log("grant_types is not a JSON array in the registration request", args("grant_types", grantTypes));
			return env;
		}
		JsonArray array = grantTypes.getAsJsonArray();
		boolean hasAuthorizationCode = false;
		for (JsonElement element : array) {
			if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()
				|| !ALLOWED.contains(OIDFJSON.getString(element))) {
				throw error("grant_types in the registration request may only contain 'authorization_code' and 'refresh_token'",
					args("grant_types", array, "unexpected", element, "allowed", ALLOWED));
			}
			if (AUTHORIZATION_CODE.equals(OIDFJSON.getString(element))) {
				hasAuthorizationCode = true;
			}
		}
		if (!hasAuthorizationCode) {
			throw error("grant_types in the registration request must contain 'authorization_code'",
				args("grant_types", array));
		}
		logSuccess("grant_types in the registration request contains 'authorization_code' and no grant type CMF does not allow",
			args("grant_types", array, "allowed", ALLOWED));
		return env;
	}
}
