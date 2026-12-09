package net.openid.conformance.condition.client;

import com.google.common.base.Strings;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;

import java.util.List;

/**
 * A test run with the 'openid_connect' variant requires an id_token, which the authorization
 * server only issues when the 'openid' scope is requested.
 */
public class EnsureScopeInClientConfigurationContainsOpenId extends AbstractCondition {

	@Override
	@PreEnvironment(required = "config")
	public Environment evaluate(Environment env) {
		String scope = env.getString("config", "client.scope");

		if (Strings.isNullOrEmpty(scope) || !List.of(scope.split(" ")).contains("openid")) {
			throw error("The 'scope' field in the 'Client' section of the test configuration does not contain 'openid', but the test was started with the 'openid_connect' variant, which expects the server to issue an id_token. Add 'openid' to the scope, or select the 'plain_oauth' variant.",
				args("scope", scope));
		}

		logSuccess("'scope' in the test configuration contains 'openid'", args("scope", scope));

		return env;
	}
}
