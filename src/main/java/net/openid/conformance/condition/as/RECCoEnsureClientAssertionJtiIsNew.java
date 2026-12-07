package net.openid.conformance.condition.as;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

/**
 * Fails if the jti of the current client assertion was already seen in an earlier client assertion
 * during this test (e.g. the same assertion reused between the PAR and token endpoints).
 */
public class RECCoEnsureClientAssertionJtiIsNew extends AbstractCondition {

	public static final String SEEN_JTIS_KEY = "recco_seen_client_assertion_jtis";

	@Override
	@PreEnvironment(required = "client_assertion")
	@PostEnvironment(required = SEEN_JTIS_KEY)
	public Environment evaluate(Environment env) {
		JsonElement jtiEl = env.getElementFromObject("client_assertion", "claims.jti");
		if (jtiEl == null || !jtiEl.isJsonPrimitive() || !jtiEl.getAsJsonPrimitive().isString()) {
			throw error("Client assertion does not contain a jti string claim", args("jti", jtiEl));
		}

		JsonObject seen = env.getObject(SEEN_JTIS_KEY);
		if (seen == null) {
			seen = new JsonObject();
			seen.add("jtis", new JsonArray());
		}
		JsonArray jtis = seen.getAsJsonArray("jtis");

		if (jtis.contains(jtiEl)) {
			throw error("Client assertion jti has already been used earlier in this test; each client assertion must have a new jti",
				args("jti", jtiEl, "previously_seen", jtis));
		}

		jtis.add(new JsonPrimitive(OIDFJSON.getString(jtiEl)));
		env.putObject(SEEN_JTIS_KEY, seen);

		logSuccess("Client assertion jti has not been used before in this test", args("jti", jtiEl));
		return env;
	}
}
