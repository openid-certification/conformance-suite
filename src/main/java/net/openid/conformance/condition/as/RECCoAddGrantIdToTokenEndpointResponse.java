package net.openid.conformance.condition.as;

import com.google.common.base.Strings;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;

import java.util.UUID;

public class RECCoAddGrantIdToTokenEndpointResponse extends AbstractCondition {

	public static final String GRANT_ID_KEY = "recco_grant_id";

	@Override
	@PreEnvironment(required = "token_endpoint_response")
	@PostEnvironment(required = "token_endpoint_response", strings = GRANT_ID_KEY)
	public Environment evaluate(Environment env) {
		String grantId = env.getString(GRANT_ID_KEY);
		if (Strings.isNullOrEmpty(grantId)) {
			grantId = UUID.randomUUID().toString();
			env.putString(GRANT_ID_KEY, grantId);
		}

		JsonObject tokenEndpointResponse = env.getObject("token_endpoint_response");
		tokenEndpointResponse.addProperty("grant_id", grantId);

		logSuccess("Added grant_id to token endpoint response", args("grant_id", grantId));
		return env;
	}
}
