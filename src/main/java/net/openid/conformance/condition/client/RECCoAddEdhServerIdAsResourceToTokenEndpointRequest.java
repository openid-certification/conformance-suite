package net.openid.conformance.condition.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

/**
 * RECCo: the token request carries exactly one 'resource' (RFC 8707), the edh_server_id of the EDH
 * under test, taken from the authorization_details in the test configuration.
 *
 * SPIKE: assumes a top-level 'edh_server_id' on the first authorization_details entry.
 */
public class RECCoAddEdhServerIdAsResourceToTokenEndpointRequest extends AbstractCondition {

	@Override
	@PreEnvironment(required = {"rar", "token_endpoint_request_form_parameters"})
	@PostEnvironment(required = "token_endpoint_request_form_parameters")
	public Environment evaluate(Environment env) {
		JsonArray payload = getJsonArrayFromEnvironment(env, "rar", "payload",
			"authorization_details in the test configuration", true);

		JsonElement first = payload.get(0);
		JsonElement edhServerId = first.isJsonObject() ? first.getAsJsonObject().get("edh_server_id") : null;
		if (edhServerId == null || !edhServerId.isJsonPrimitive() || !edhServerId.getAsJsonPrimitive().isString()) {
			throw error("The first authorization_details entry in the test configuration has no edh_server_id string",
				args("authorization_details", payload));
		}

		JsonObject form = env.getObject("token_endpoint_request_form_parameters");
		form.addProperty("resource", OIDFJSON.getString(edhServerId));

		logSuccess("Added the EDH's edh_server_id as the token request 'resource'", args("resource", edhServerId));
		return env;
	}
}
