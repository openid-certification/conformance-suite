package net.openid.conformance.mcp.condition;

import com.google.common.base.Strings;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

import java.util.ArrayList;
import java.util.List;

/**
 * MCP-AUTHZ-scope-selection-strategy: clients "MUST treat the scopes provided in the challenge as
 * authoritative" and SHOULD select scopes in this order: 1. the `scope` parameter from the
 * WWW-Authenticate header; 2. all of `scopes_supported` from the protected resource metadata,
 * "omitting the scope parameter if scopes_supported is undefined".
 *
 * Writes the chosen value to `authorization_endpoint_request.scope` (or removes it) and records it
 * as string `mcp_requested_scope` when set.
 */
public class SetMcpScopeFromChallengeOrMetadata extends AbstractCondition {

	@Override
	@PreEnvironment(required = {"authorization_endpoint_request", ExtractMcpWwwAuthenticateChallenge.KEY, "oauth_protected_resource_metadata"})
	@PostEnvironment(required = "authorization_endpoint_request")
	public Environment evaluate(Environment env) {
		JsonObject request = env.getObject("authorization_endpoint_request");
		String challengeScope = env.getString(ExtractMcpWwwAuthenticateChallenge.KEY, "params.scope");
		String chosen;
		String source;
		if (!Strings.isNullOrEmpty(challengeScope)) {
			chosen = challengeScope;
			source = "WWW-Authenticate scope parameter";
		} else {
			JsonElement supported = env.getElementFromObject("oauth_protected_resource_metadata", "scopes_supported");
			if (supported != null && supported.isJsonArray()) {
				JsonArray arr = supported.getAsJsonArray();
				List<String> scopes = new ArrayList<>();
				for (JsonElement e : arr) {
					if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
						throw error("scopes_supported in the protected resource metadata contains a non-string entry", args("scopes_supported", arr));
					}
					scopes.add(OIDFJSON.getString(e));
				}
				chosen = scopes.isEmpty() ? null : String.join(" ", scopes);
				source = "scopes_supported in protected resource metadata";
			} else {
				chosen = null;
				source = "none available";
			}
		}
		if (chosen == null) {
			request.remove("scope");
			env.putObject("authorization_endpoint_request", request);
			logSuccess("Neither a challenge scope nor scopes_supported is available; omitting the scope parameter from the authorization request");
			return env;
		}
		request.addProperty("scope", chosen);
		env.putObject("authorization_endpoint_request", request);
		env.putString("mcp_requested_scope", chosen);
		logSuccess("Set the scope for the authorization request", args("scope", chosen, "source", source));
		return env;
	}
}
