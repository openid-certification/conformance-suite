package net.openid.conformance.condition.as;

import com.google.common.base.Strings;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;

public class RECCoEnsureClientAssertionSigningAlgIsPS256 extends AbstractCondition {

	@Override
	@PreEnvironment(required = "client_assertion")
	public Environment evaluate(Environment env) {
		String alg = env.getString("client_assertion", "header.alg");
		if (Strings.isNullOrEmpty(alg)) {
			throw error("Client assertion does not contain an alg header");
		}
		if (!"PS256".equals(alg)) {
			throw error("Client assertion must be signed with PS256", args("alg", alg));
		}
		logSuccess("Client assertion is signed with PS256");
		return env;
	}
}
