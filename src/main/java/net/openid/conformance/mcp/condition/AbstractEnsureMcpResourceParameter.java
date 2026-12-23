package net.openid.conformance.mcp.condition;

import com.google.common.base.Strings;
import com.google.gson.JsonElement;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * Authorization-server side check of the RFC 8707 `resource` parameter an MCP client sends.
 *
 * MCP-AUTHZ-resource-parameter-implementation: the `resource` parameter "MUST be included in both
 * authorization requests and token requests", "MUST identify the MCP server that the client
 * intends to use the token with" and "MUST use the canonical URI of the MCP server".
 * MCP-AUTHZ-canonical-server-uri: a canonical URI has a scheme and no fragment; "implementations
 * SHOULD accept uppercase scheme and host components"; the form without a trailing slash SHOULD
 * be used.
 *
 * Subclasses say where the parameter is; the expected value is the string `mcp_endpoint_url`.
 */
public abstract class AbstractEnsureMcpResourceParameter extends AbstractCondition {

	protected abstract JsonElement getResourceParameter(Environment env);

	protected abstract String requestDescription();

	@Override
	@PreEnvironment(strings = "mcp_endpoint_url")
	public Environment evaluate(Environment env) {
		String expected = env.getString("mcp_endpoint_url");
		JsonElement el = getResourceParameter(env);
		if (el == null || el.isJsonNull()) {
			throw error("The " + requestDescription() + " does not contain the resource parameter", args("expected", expected));
		}
		if (el.isJsonArray()) {
			// RFC 8707 allows multiple values, but an MCP client requests a token for one server
			if (el.getAsJsonArray().size() != 1) {
				throw error("The " + requestDescription() + " contains more than one resource parameter",
					args("resource", el, "expected", expected));
			}
			el = el.getAsJsonArray().get(0);
		}
		String actual = OIDFJSON.isString(el) ? OIDFJSON.getString(el) : null;
		if (Strings.isNullOrEmpty(actual)) {
			throw error("The resource parameter in the " + requestDescription() + " is empty", args("expected", expected));
		}
		URI uri;
		try {
			uri = new URI(actual);
		} catch (URISyntaxException e) {
			throw error("The resource parameter is not a valid URI", e, args("resource", actual));
		}
		if (uri.getScheme() == null || !uri.isAbsolute()) {
			throw error("The resource parameter is not an absolute URI; it must include a scheme", args("resource", actual));
		}
		if (uri.getFragment() != null || actual.contains("#")) {
			throw error("The resource parameter contains a fragment, which is not permitted in a canonical MCP server URI", args("resource", actual));
		}
		if (actual.equals(expected)) {
			logSuccess("The " + requestDescription() + " contains the canonical URI of this MCP server as the resource parameter", args("resource", actual));
			return env;
		}
		// accept uppercase scheme/host (SHOULD) and a trailing slash difference (technically valid) with a note
		String normalisedActual = normalise(uri);
		String normalisedExpected = normalise(URI.create(expected));
		if (normalisedActual.equals(normalisedExpected)) {
			if (actual.endsWith("/") && !expected.endsWith("/")) {
				log("The resource parameter identifies this MCP server but carries a trailing slash; the specification says implementations SHOULD use the form without it",
					args("resource", actual, "canonical", expected));
			}
			logSuccess("The " + requestDescription() + " resource parameter identifies this MCP server (after case-normalising scheme and host)",
				args("resource", actual, "canonical", expected));
			return env;
		}
		throw error("The resource parameter in the " + requestDescription() + " does not identify this MCP server",
			args("resource", actual, "expected", expected));
	}

	private static String normalise(URI uri) {
		String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
		String authority = uri.getRawAuthority() == null ? "" : uri.getRawAuthority().toLowerCase(Locale.ROOT);
		String path = uri.getRawPath() == null ? "" : uri.getRawPath();
		if (path.endsWith("/")) {
			path = path.substring(0, path.length() - 1);
		}
		String query = uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery();
		return scheme + "://" + authority + path + query;
	}
}
