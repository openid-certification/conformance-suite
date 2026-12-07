package net.openid.conformance.condition.client;

import com.google.gson.JsonElement;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;

/**
 * RECCo EDH-1: "Validate data is returned".
 *
 * SPIKE: only checks for a non-empty JSON body; replace with validation against the RECCo EDH API
 * specification once published.
 */
public class RECCoEnsureEdhResponseContainsData extends AbstractCondition {

	@Override
	@PreEnvironment(required = "resource_endpoint_response_full")
	public Environment evaluate(Environment env) {
		JsonElement body = env.getElementFromObject("resource_endpoint_response_full", "body_json");
		if (body == null || body.isJsonNull()) {
			throw error("The EDH data endpoint did not return a JSON body",
				args("response", env.getObject("resource_endpoint_response_full")));
		}
		boolean empty = (body.isJsonObject() && body.getAsJsonObject().size() == 0)
			|| (body.isJsonArray() && body.getAsJsonArray().size() == 0);
		if (empty) {
			throw error("The EDH data endpoint returned an empty JSON body", args("body", body));
		}

		logSuccess("The EDH data endpoint returned data", args("body", body));
		return env;
	}
}
