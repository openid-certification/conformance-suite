package net.openid.conformance.openid.federation;

import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.util.OAuthUriUtil;

import java.util.Map;

public class AppendSubToFederationEndpointUrl extends AbstractCondition {

	@Override
	@PreEnvironment(strings = { "federation_endpoint_url" })
	public Environment evaluate(Environment env) {

		String sub = env.getString("expected_sub");
		String endpoint = env.getString("federation_endpoint_url");

		String endpointUrlWithSubParam = sub == null ? endpoint
			: OAuthUriUtil.appendFormUrlEncodedQuery(endpoint, Map.of("sub", sub));

		env.putString("federation_endpoint_url", endpointUrlWithSubParam);

		logSuccess("Appended sub parameter to endpoint", args("federation_endpoint_url", endpointUrlWithSubParam, "sub", sub));

		return env;
	}

}
