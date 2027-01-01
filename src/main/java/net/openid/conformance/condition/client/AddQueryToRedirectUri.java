package net.openid.conformance.condition.client;

import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.util.OAuthUriUtil;

import java.util.Map;

public class AddQueryToRedirectUri extends AbstractCondition {

	@Override
	@PreEnvironment(strings = "redirect_uri")
	public Environment evaluate(Environment env) {

		String redirectUri = env.getString("redirect_uri");

		String redirectUriWithQuery = OAuthUriUtil.appendFormUrlEncodedQuery(redirectUri, Map.of("bar", "foo"));

		env.putString("redirect_uri", redirectUriWithQuery);

		log("Updated redirect_uri", args("redirect_uri", redirectUriWithQuery));

		return env;
	}

}
