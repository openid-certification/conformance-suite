package net.openid.conformance.condition.as;

import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;

import java.time.Instant;

/**
 * RECCo Security Profile: request object exp must be no more than 10 minutes after nbf, and nbf no
 * more than 10 minutes in the past (nor in the future, allowing for clock skew).
 */
public class RECCoValidateRequestObjectLifetime extends AbstractCondition {

	private static final long TEN_MINUTES_SECONDS = 10 * 60;
	private static final long TIME_SKEW_SECONDS = 5 * 60;

	@Override
	@PreEnvironment(required = "authorization_request_object")
	public Environment evaluate(Environment env) {
		Long nbf = env.getLong("authorization_request_object", "claims.nbf");
		Long exp = env.getLong("authorization_request_object", "claims.exp");

		if (nbf == null) {
			throw error("Request object does not contain an nbf claim");
		}
		if (exp == null) {
			throw error("Request object does not contain an exp claim");
		}

		Instant now = Instant.now();
		Instant nbfInstant = Instant.ofEpochSecond(nbf);
		Instant expInstant = Instant.ofEpochSecond(exp);

		if (exp - nbf > TEN_MINUTES_SECONDS) {
			throw error("Request object exp is more than 10 minutes after nbf",
				args("nbf", nbfInstant, "exp", expInstant, "lifetime_seconds", exp - nbf));
		}
		if (exp <= nbf) {
			throw error("Request object exp is not after nbf", args("nbf", nbfInstant, "exp", expInstant));
		}
		if (nbfInstant.isBefore(now.minusSeconds(TEN_MINUTES_SECONDS + TIME_SKEW_SECONDS))) {
			throw error("Request object nbf is more than 10 minutes in the past", args("nbf", nbfInstant, "now", now));
		}
		if (nbfInstant.isAfter(now.plusSeconds(TIME_SKEW_SECONDS))) {
			throw error("Request object nbf is in the future", args("nbf", nbfInstant, "now", now, "allowed_skew_seconds", TIME_SKEW_SECONDS));
		}

		logSuccess("Request object nbf and exp are within the RECCo limits",
			args("nbf", nbfInstant, "exp", expInstant, "lifetime_seconds", exp - nbf));
		return env;
	}
}
