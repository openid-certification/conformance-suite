package net.openid.conformance.mcp.condition;

import com.google.common.base.Strings;
import com.google.gson.JsonElement;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

/**
 * MCP-AUTHZ-authorization-response-validation (RFC 9207 §2.4): the client MUST compare a present
 * `iss` with the issuer recorded before the redirect "using simple string comparison" with no
 * normalisation; if `authorization_response_iss_parameter_supported` is true and `iss` is absent
 * the response MUST be rejected; if the parameter is false/absent and `iss` is absent, proceed.
 *
 * `mcp_authorization_server_issuer` is the value recorded before the redirect; `server` is the
 * validated metadata document.
 */
public class ValidateMcpAuthorizationResponseIss extends AbstractCondition {

	@Override
	@PreEnvironment(required = {"authorization_endpoint_response", "server"}, strings = "mcp_authorization_server_issuer")
	public Environment evaluate(Environment env) {
		String expected = env.getString("mcp_authorization_server_issuer");
		JsonElement issEl = env.getElementFromObject("authorization_endpoint_response", "iss");
		Boolean advertised = env.getBoolean("server", "authorization_response_iss_parameter_supported");
		boolean supported = Boolean.TRUE.equals(advertised);

		if (issEl == null) {
			if (supported) {
				throw error("Authorization server advertises authorization_response_iss_parameter_supported=true but the authorization response has no iss parameter; the response must be rejected",
					args("authorization_endpoint_response", env.getObject("authorization_endpoint_response")));
			}
			log("Authorization response has no iss parameter and the server does not advertise support for it; the specification says servers SHOULD include iss (MCP-AUTHZ-authorization-response-validation)");
			return env;
		}
		String iss = OIDFJSON.isString(issEl) ? OIDFJSON.getString(issEl) : null;
		if (Strings.isNullOrEmpty(iss) || !iss.equals(expected)) {
			throw error("iss in the authorization response is not identical to the issuer recorded before the redirect",
				args("iss", issEl, "expected", expected));
		}
		logSuccess("iss in the authorization response matches the recorded issuer", args("iss", iss, "authorization_response_iss_parameter_supported", advertised));
		return env;
	}
}
