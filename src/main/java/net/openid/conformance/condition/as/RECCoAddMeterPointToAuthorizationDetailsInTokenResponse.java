package net.openid.conformance.condition.as;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.condition.rs.RECCoRsPathConstants;
import net.openid.conformance.testmodule.Environment;

/**
 * Playing the CCS, the suite returns the authorization_details as granted, with a meter point it has
 * chosen in verified_MPAN.
 *
 * SPIKE: always uses an electricity MPAN; gas (verified_MPRN) and the exact placement of the field
 * depend on the RECCo permission schema.
 */
public class RECCoAddMeterPointToAuthorizationDetailsInTokenResponse extends AbstractCondition {

	@Override
	@PreEnvironment(required = "token_endpoint_response")
	@PostEnvironment(required = "token_endpoint_response")
	public Environment evaluate(Environment env) {
		JsonObject tokenEndpointResponse = env.getObject("token_endpoint_response");
		JsonElement detailsEl = tokenEndpointResponse.get("authorization_details");
		if (detailsEl == null || !detailsEl.isJsonArray()) {
			throw error("token_endpoint_response does not contain authorization_details to add the meter point to",
				args("token_endpoint_response", tokenEndpointResponse));
		}

		// copy, so that the authorization_details captured from the request are left untouched
		JsonArray granted = detailsEl.getAsJsonArray().deepCopy();
		for (JsonElement entry : granted) {
			if (entry.isJsonObject()) {
				entry.getAsJsonObject().addProperty("verified_MPAN", RECCoRsPathConstants.RECCO_TEST_MPAN);
			}
		}
		tokenEndpointResponse.add("authorization_details", granted);

		logSuccess("Added the suite's meter point to the granted authorization_details",
			args("authorization_details", granted));
		return env;
	}
}
