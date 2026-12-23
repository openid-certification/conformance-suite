package net.openid.conformance.mcp.condition;

import com.google.common.base.Strings;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resource-server side token check for the suite's MCP endpoint.
 *
 * MCP-AUTHZ-token-requirements: "MCP client MUST use the Authorization request header field ...
 * Authorization: Bearer <access-token>"; "Access tokens MUST NOT be included in the URI query string".
 * MCP-AUTHZ-token-handling: "MCP servers MUST validate that access tokens were issued specifically
 * for them as the intended audience ... Invalid or expired tokens MUST receive an HTTP 401 response."
 *
 * The suite's own AS issued `access_token` for this MCP server only, so audience binding reduces
 * to an exact match. On failure the module answers 401 with a `WWW-Authenticate` challenge
 * (RFC 9728 §5.1); `mcp_token_outcome` records which case applied so the module can pick the
 * `error` parameter: `missing` (no token - no error code, RFC 6750 §3.1) or `invalid`
 * (`invalid_token`).
 *
 * A request with no token at all is not a client fault: MCP-DISCOVERY-protected-resource-metadata-
 * discovery-requirements has the client start unauthenticated and learn the metadata location from
 * the 401 challenge, so that case is logged as information rather than as a failing check.
 */
public class ValidateMcpBearerAccessToken extends AbstractMcpRequestCheck {

	private static final Pattern BEARER = Pattern.compile("^Bearer\\s+(\\S+)\\s*$", Pattern.CASE_INSENSITIVE);

	@Override
	@PreEnvironment(required = "incoming_request")
	@PostEnvironment(strings = "mcp_token_outcome")
	public Environment evaluate(Environment env) {
		String expected = env.getString("access_token");
		String queryToken = env.getString("incoming_request", "query_string_params.access_token");
		String auth = env.getString("incoming_request", "headers.authorization");

		if (!Strings.isNullOrEmpty(queryToken)) {
			env.putString("mcp_token_outcome", "invalid");
			throw reject(env, 401, null, "Access token was sent in the URI query string; tokens must only be sent in the Authorization header",
				args("access_token", queryToken));
		}
		if (Strings.isNullOrEmpty(auth)) {
			env.putString("mcp_token_outcome", "missing");
			log("No Authorization header on the request; the MCP server answers 401 with a WWW-Authenticate challenge so the client can discover the protected resource metadata");
			return env;
		}
		Matcher m = BEARER.matcher(auth);
		if (!m.matches()) {
			env.putString("mcp_token_outcome", "invalid");
			throw reject(env, 401, null, "Authorization header is not a Bearer token", args("authorization", auth));
		}
		String presented = m.group(1);
		if (expected == null) {
			env.putString("mcp_token_outcome", "invalid");
			throw reject(env, 401, null, "A bearer token was presented but this test has not issued one yet", args("presented", presented));
		}
		if (!expected.equals(presented)) {
			env.putString("mcp_token_outcome", "invalid");
			throw reject(env, 401, null, "Bearer token is not the access token this test issued for this MCP server",
				args("presented", presented, "expected", expected));
		}
		env.putString("mcp_token_outcome", "valid");
		logSuccess("Bearer token in the Authorization header is the access token issued for this MCP server");
		return env;
	}
}
