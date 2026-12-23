package net.openid.conformance.mcp.condition;

import com.google.common.base.Strings;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;

import java.net.URI;
import java.util.Locale;

/**
 * MCP-HTTP-security-endpoint: "Servers MUST validate the Origin header on all incoming
 * connections to prevent DNS rebinding attacks. If the Origin header is present and invalid,
 * servers MUST respond with HTTP 403 Forbidden."
 *
 * The suite accepts an absent Origin (non-browser clients do not send one) or one matching the
 * origin of its own base URL. Anything else is invalid.
 */
public class EnsureMcpRequestOriginIsValid extends AbstractMcpRequestCheck {

	@Override
	@PreEnvironment(required = "incoming_request", strings = "base_url")
	public Environment evaluate(Environment env) {
		String origin = env.getString("incoming_request", "headers.origin");
		if (Strings.isNullOrEmpty(origin)) {
			logSuccess("No Origin header on the request; nothing to validate");
			return env;
		}
		URI base = URI.create(env.getString("base_url"));
		String expected = (base.getScheme() + "://" + base.getRawAuthority()).toLowerCase(Locale.ROOT);
		if (expected.equals(origin.trim().toLowerCase(Locale.ROOT))) {
			logSuccess("Origin header matches the MCP server's own origin", args("origin", origin));
			return env;
		}
		throw reject(env, 403, null, "Origin header is present and is not an origin this MCP server accepts",
			args("origin", origin, "expected", expected));
	}
}
