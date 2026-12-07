package net.openid.conformance.condition.as;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

import java.util.ArrayList;
import java.util.List;

/**
 * RECCo Security Profile: the authorization_code token request must carry exactly one 'resource'
 * parameter (RFC 8707), matching an edh_server_id in the authorization_details granted.
 *
 * SPIKE: assumes each authorization_details entry carries a top-level 'edh_server_id' string; confirm
 * against the RECCo permission schema once published.
 */
public class RECCoValidateTokenRequestResourceParameter extends AbstractCondition {

	@Override
	@PreEnvironment(required = {"token_endpoint_request", "rich_authorization_request"})
	public Environment evaluate(Environment env) {
		JsonElement resourceEl = env.getElementFromObject("token_endpoint_request", "body_form_params.resource");
		if (resourceEl == null) {
			throw error("Token request does not contain a 'resource' parameter");
		}
		// repeated form parameters are captured as a JSON array by the dispatcher
		if (resourceEl.isJsonArray()) {
			throw error("Token request contains more than one 'resource' parameter; exactly one is required",
				args("resource", resourceEl));
		}
		String resource = OIDFJSON.getString(resourceEl);

		JsonArray authorizationDetails = getJsonArrayFromEnvironment(env, "rich_authorization_request", "rar",
			"authorization_details from the authorization request", true);

		List<String> edhServerIds = new ArrayList<>();
		for (JsonElement entry : authorizationDetails) {
			if (entry.isJsonObject() && entry.getAsJsonObject().has("edh_server_id")) {
				JsonElement id = entry.getAsJsonObject().get("edh_server_id");
				if (id.isJsonPrimitive()) {
					edhServerIds.add(OIDFJSON.getString(id));
				}
			}
		}

		if (!edhServerIds.contains(resource)) {
			throw error("Token request 'resource' does not match any edh_server_id in the authorization_details",
				args("resource", resource, "edh_server_ids", edhServerIds));
		}

		logSuccess("Token request contains exactly one 'resource', matching an edh_server_id in the authorization_details",
			args("resource", resource));
		return env;
	}
}
