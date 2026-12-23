package net.openid.conformance.mcp.condition;

import com.google.common.base.Strings;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses the `WWW-Authenticate` header of the 401 from the MCP server into `mcp_www_authenticate`:
 * `{scheme, params:{...}}` with the RFC 9728 §5.1 `resource_metadata` and RFC 6750 §3 `scope`
 * and `error` parameters.
 *
 * MCP-DISCOVERY-protected-resource-metadata-discovery-requirements: "MCP clients MUST be able to
 * parse WWW-Authenticate headers and respond appropriately to HTTP 401 Unauthorized responses".
 * A missing header is not itself an error for the server - the well-known discovery path is the
 * other permitted mechanism - so the condition then records an empty object and logs.
 */
public class ExtractMcpWwwAuthenticateChallenge extends AbstractCondition {

	public static final String KEY = "mcp_www_authenticate";

	// auth-param = token "=" ( token / quoted-string )   (RFC 9110 §11.2)
	private static final Pattern PARAM = Pattern.compile("\\s*([A-Za-z0-9!#$%&'*+.^_`|~-]+)\\s*=\\s*(?:\"((?:[^\"\\\\]|\\\\.)*)\"|([A-Za-z0-9!#$%&'*+.^_`|~-]+))\\s*(?:,|$)");

	@Override
	@PreEnvironment(required = CallMcpEndpoint.RESPONSE_KEY)
	@PostEnvironment(required = KEY)
	public Environment evaluate(Environment env) {
		JsonElement headerEl = env.getElementFromObject(CallMcpEndpoint.RESPONSE_KEY, "headers.www-authenticate");
		JsonObject result = new JsonObject();
		if (headerEl == null) {
			env.putObject(KEY, result);
			log("The 401 response carries no WWW-Authenticate header; the client will fall back to the well-known protected resource metadata URIs");
			return env;
		}
		String header = headerEl.isJsonArray() && headerEl.getAsJsonArray().size() > 0
			? OIDFJSON.getString(headerEl.getAsJsonArray().get(0))
			: OIDFJSON.getString(headerEl);
		JsonObject parsed = parse(header);
		if (parsed == null) {
			throw error("Could not parse the WWW-Authenticate header", args("www_authenticate", header));
		}
		env.putObject(KEY, parsed);
		if (!"bearer".equalsIgnoreCase(OIDFJSON.getString(parsed.get("scheme")))) {
			throw error("WWW-Authenticate challenge does not use the Bearer scheme", args("www_authenticate", header));
		}
		JsonObject params = parsed.getAsJsonObject("params");
		if (!params.has("resource_metadata")) {
			log("WWW-Authenticate challenge has no resource_metadata parameter; the client will fall back to the well-known protected resource metadata URIs",
				args("www_authenticate", header));
		}
		if (!params.has("scope")) {
			log("WWW-Authenticate challenge has no scope parameter; the specification says servers SHOULD include one (MCP-AUTHZ-scope-selection-strategy)",
				args("www_authenticate", header));
		}
		logSuccess("Parsed the WWW-Authenticate challenge", args("www_authenticate", header, "parsed", parsed));
		return env;
	}

	/** Returns {scheme, params} for the first challenge in the header, or null if unparseable. */
	public static JsonObject parse(String header) {
		if (Strings.isNullOrEmpty(header)) {
			return null;
		}
		String trimmed = header.trim();
		int space = trimmed.indexOf(' ');
		String scheme = space < 0 ? trimmed : trimmed.substring(0, space);
		String rest = space < 0 ? "" : trimmed.substring(space + 1);
		JsonObject params = new JsonObject();
		Matcher m = PARAM.matcher(rest);
		int pos = 0;
		while (pos < rest.length() && m.find(pos) && m.start() == pos) {
			String name = m.group(1).toLowerCase();
			String value = m.group(2) != null ? m.group(2).replaceAll("\\\\(.)", "$1") : m.group(3);
			// a token here means the start of a second challenge ("Bearer realm=x, Basic realm=y"); stop
			params.addProperty(name, value);
			pos = m.end();
		}
		if (pos < rest.length() && !rest.substring(pos).isBlank()) {
			// trailing garbage we could not parse
			return null;
		}
		JsonObject out = new JsonObject();
		out.addProperty("scheme", scheme);
		out.add("params", params);
		return out;
	}
}
