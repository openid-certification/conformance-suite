package net.openid.conformance.mcp.condition;

import com.google.common.base.Strings;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.condition.as.CreateEffectiveAuthorizationRequestParameters;
import net.openid.conformance.testmodule.Environment;

import java.util.regex.Pattern;

/**
 * MCP-AUTHZ-SEC-authorization-code-protection: "MCP clients MUST implement PKCE according to OAuth
 * 2.1 Section 7.5.2 and MUST verify PKCE support before proceeding with authorization"; the
 * S256 code challenge method is required (RFC 7636 §4.2: BASE64URL(SHA256(verifier)), 43 chars).
 *
 * Stores `code_challenge` and `code_challenge_method` for the token endpoint's
 * {@link net.openid.conformance.condition.as.ValidateCodeVerifierWithS256}.
 */
public class EnsureMcpAuthorizationRequestContainsS256CodeChallenge extends AbstractCondition {

	private static final Pattern S256_CHALLENGE = Pattern.compile("^[A-Za-z0-9_-]{43}$");

	@Override
	@PreEnvironment(required = CreateEffectiveAuthorizationRequestParameters.ENV_KEY)
	@PostEnvironment(strings = {"code_challenge", "code_challenge_method"})
	public Environment evaluate(Environment env) {
		String challenge = env.getString(CreateEffectiveAuthorizationRequestParameters.ENV_KEY, CreateEffectiveAuthorizationRequestParameters.CODE_CHALLENGE);
		String method = env.getString(CreateEffectiveAuthorizationRequestParameters.ENV_KEY, CreateEffectiveAuthorizationRequestParameters.CODE_CHALLENGE_METHOD);
		if (Strings.isNullOrEmpty(challenge)) {
			throw error("The authorization request does not contain a code_challenge; MCP clients must use PKCE");
		}
		if (Strings.isNullOrEmpty(method)) {
			throw error("The authorization request does not contain code_challenge_method; MCP requires S256 (the OAuth default of 'plain' is not permitted)",
				args("code_challenge", challenge));
		}
		if (!"S256".equals(method)) {
			throw error("code_challenge_method must be S256", args("code_challenge_method", method));
		}
		if (!S256_CHALLENGE.matcher(challenge).matches()) {
			throw error("code_challenge is not a 43 character base64url string, as an S256 challenge must be", args("code_challenge", challenge));
		}
		env.putString("code_challenge", challenge);
		env.putString("code_challenge_method", method);
		logSuccess("The authorization request contains an S256 PKCE code challenge", args("code_challenge", challenge, "code_challenge_method", method));
		return env;
	}
}
