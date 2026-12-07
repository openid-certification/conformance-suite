package net.openid.conformance.condition.as;

import com.google.common.base.Strings;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.testmodule.Environment;

/**
 * RECCo: every server-to-server request from the ATP must carry a new x-fapi-interaction-id.
 * Must run after ExtractFapiInteractionIdHeader, which populates 'fapi_interaction_id'.
 */
public class RECCoEnsureFapiInteractionIdIsNew extends AbstractCondition {

	public static final String SEEN_IDS_KEY = "recco_seen_fapi_interaction_ids";

	@Override
	@PostEnvironment(required = SEEN_IDS_KEY)
	public Environment evaluate(Environment env) {
		String interactionId = env.getString("fapi_interaction_id");
		if (Strings.isNullOrEmpty(interactionId)) {
			throw error("No x-fapi-interaction-id was found in the request, so it cannot be checked for reuse");
		}

		JsonObject seen = env.getObject(SEEN_IDS_KEY);
		if (seen == null) {
			seen = new JsonObject();
			seen.add("ids", new JsonArray());
		}
		JsonArray ids = seen.getAsJsonArray("ids");
		JsonPrimitive idPrimitive = new JsonPrimitive(interactionId);

		if (ids.contains(idPrimitive)) {
			throw error("x-fapi-interaction-id has already been used in an earlier request in this test; each request must use a new value",
				args("x-fapi-interaction-id", interactionId, "previously_seen", ids));
		}

		ids.add(idPrimitive);
		env.putObject(SEEN_IDS_KEY, seen);

		logSuccess("x-fapi-interaction-id has not been used before in this test", args("x-fapi-interaction-id", interactionId));
		return env;
	}
}
