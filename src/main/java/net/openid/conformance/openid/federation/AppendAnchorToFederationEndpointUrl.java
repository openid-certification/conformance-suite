package net.openid.conformance.openid.federation;

import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.util.OAuthUriUtil;

import java.util.Map;

public class AppendAnchorToFederationEndpointUrl extends AbstractCondition {

	@Override
	@PreEnvironment(required = "config", strings = { "federation_endpoint_url" })
	public Environment evaluate(Environment env) {

		String anchor = env.getString("config", "federation.de_trust_anchor");
		String endpoint = env.getString("federation_endpoint_url");

		String endpointUrlWithAnchorParam = anchor == null ? endpoint
			: OAuthUriUtil.appendFormUrlEncodedQuery(endpoint, Map.of("trust_anchor", anchor));

		env.putString("federation_endpoint_url", endpointUrlWithAnchorParam);

		logSuccess("Appended anchor parameter to endpoint", args("federation_endpoint_url", endpointUrlWithAnchorParam, "trust_anchor", anchor));

		return env;
	}

}
