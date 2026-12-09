package net.openid.conformance.condition.client;

import com.google.common.base.Strings;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;

import java.util.List;

/**
 * A test run with the 'plain_oauth' variant requires that no id_token is issued, which cannot hold
 * when the 'openid' scope is requested.
 */
public class EnsureScopeInClientConfigurationDoesNotContainOpenId extends AbstractCondition {

	@Override
	@PreEnvironment(required = "config")
	public Environment evaluate(Environment env) {
		String scope = env.getString("config", "client.scope");

		if (!Strings.isNullOrEmpty(scope) && List.of(scope.split(" ")).contains("openid")) {
			throw error("The 'scope' field in the 'Client' section of the test configuration contains 'openid', but the test was started with the 'plain_oauth' variant, which expects the server not to issue an id_token. Remove 'openid' from the scope, or select the 'openid_connect' variant.",
				args("scope", scope));
		}

		logSuccess("'scope' in the test configuration does not contain 'openid'", args("scope", scope));

		return env;
	}
}
