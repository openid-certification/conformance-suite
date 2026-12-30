package net.openid.conformance.mcp.condition;

import com.google.common.base.Strings;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

/**
 * MCP-AUTHZ-runtime-insufficient-scope-errors: when a request carries a valid token whose scopes
 * are insufficient, the server SHOULD answer 403 with a Bearer challenge carrying
 * `error="insufficient_scope"` and a `scope` parameter naming "the minimum scopes needed for the
 * operation". A client that sees that (MCP-AUTHZ-step-up-authorization-flow) re-authorizes with the
 * challenged scope set and retries the original request.
 *
 * Sets the boolean `mcp_step_up_required`; when true, `mcp_step_up_scope` holds the scope the
 * challenge asked for and `mcp_step_up_challenge` the parsed challenge. Any other response (a 200,
 * a JSON-RPC error, an unrelated HTTP error) clears the flag and is left for the normal response
 * validation to judge.
 */
public class CheckMcpResponseForInsufficientScope extends AbstractCondition {

	public static final String FLAG = "mcp_step_up_required";
	public static final String SCOPE = "mcp_step_up_scope";
	public static final String CHALLENGE = "mcp_step_up_challenge";

	@Override
	@PreEnvironment(required = CallMcpEndpoint.RESPONSE_KEY)
	public Environment evaluate(Environment env) {
		env.putBoolean(FLAG, false);
		env.removeNativeValue(SCOPE);
		env.removeObject(CHALLENGE);

		Integer status = env.getInteger(CallMcpEndpoint.RESPONSE_KEY, "status");
		JsonElement headerEl = env.getElementFromObject(CallMcpEndpoint.RESPONSE_KEY, "headers.www-authenticate");
		String header = null;
		if (headerEl != null) {
			header = headerEl.isJsonArray() && headerEl.getAsJsonArray().size() > 0
				? OIDFJSON.getString(headerEl.getAsJsonArray().get(0))
				: OIDFJSON.getString(headerEl);
		}
		JsonObject parsed = header == null ? null : ExtractMcpWwwAuthenticateChallenge.parse(header);
		String error = parsed == null ? null : paramOrNull(parsed, "error");
		boolean insufficientScope = parsed != null
			&& "bearer".equalsIgnoreCase(OIDFJSON.getString(parsed.get("scheme")))
			&& "insufficient_scope".equals(error);

		if (!insufficientScope) {
			log("The MCP server did not answer with an insufficient_scope challenge", args("status", status, "www_authenticate", header));
			return env;
		}

		if (status == null || status != 403) {
			// RFC 6750 §3.1 and the MCP error handling table both put insufficient_scope on 403
			throw error("The MCP server answered a request with insufficient scope with an insufficient_scope challenge but not HTTP 403",
				args("status", status, "www_authenticate", header));
		}

		JsonObject params = parsed.getAsJsonObject("params");
		String scope = paramOrNull(parsed, "scope");
		if (Strings.isNullOrEmpty(scope)) {
			throw error("The insufficient_scope challenge has no scope parameter, so the client cannot tell what to request in a step-up authorization",
				args("www_authenticate", header, "parsed", parsed));
		}
		if (!params.has("resource_metadata")) {
			log("The insufficient_scope challenge has no resource_metadata parameter; the specification lists it among the challenge parameters \"for consistency with 401 responses\"",
				args("www_authenticate", header));
		}

		env.putBoolean(FLAG, true);
		env.putString(SCOPE, scope);
		env.putObject(CHALLENGE, parsed);
		logSuccess("The MCP server answered with HTTP 403 and an insufficient_scope challenge; the client will step up to the challenged scope",
			args("status", status, "www_authenticate", header, "scope", scope, "previous_scope", env.getString("mcp_requested_scope")));
		return env;
	}

	private static String paramOrNull(JsonObject parsed, String name) {
		JsonObject params = parsed.getAsJsonObject("params");
		JsonElement v = params == null ? null : params.get(name);
		return OIDFJSON.isString(v) ? OIDFJSON.getString(v) : null;
	}
}
