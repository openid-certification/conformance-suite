package net.openid.conformance.mcp.condition;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

import java.util.Locale;

/**
 * MCP-DISCOVERY-authorization-server-location: "The Protected Resource Metadata document returned
 * by the MCP server MUST include the authorization_servers field containing at least one
 * authorization server."
 * RFC 9728 §3.3: "The resource value returned MUST be identical to the protected resource's
 * resource identifier value into which the well-known URI string was inserted" (when fetched via
 * the well-known path); when the URL came from WWW-Authenticate the `resource` MUST still identify
 * this resource (§3.3 / §5.1).
 *
 * Records the first authorization server as string `mcp_authorization_server_issuer`.
 */
public class ValidateMcpProtectedResourceMetadata extends AbstractCondition {

	@Override
	@PreEnvironment(required = "oauth_protected_resource_metadata", strings = "mcp_endpoint_url")
	@PostEnvironment(strings = "mcp_authorization_server_issuer")
	public Environment evaluate(Environment env) {
		JsonObject prm = env.getObject("oauth_protected_resource_metadata");
		String mcpEndpoint = env.getString("mcp_endpoint_url");

		JsonElement resource = prm.get("resource");
		if (resource == null || !resource.isJsonPrimitive() || !resource.getAsJsonPrimitive().isString()) {
			throw error("Protected resource metadata has no string 'resource' member", args("oauth_protected_resource_metadata", prm));
		}
		if (!OIDFJSON.getString(resource).equals(mcpEndpoint)) {
			if (OIDFJSON.getString(resource).toLowerCase(Locale.ROOT).replaceAll("/+$", "").equals(mcpEndpoint.toLowerCase(Locale.ROOT).replaceAll("/+$", ""))) {
				log("'resource' identifies this MCP server but is not byte-identical to the endpoint URL configured for this test; RFC 9728 §3.3 requires an identical value",
					args("resource", resource, "mcp_endpoint_url", mcpEndpoint));
			} else {
				throw error("'resource' in the protected resource metadata does not identify the MCP server endpoint",
					args("resource", resource, "mcp_endpoint_url", mcpEndpoint));
			}
		}

		JsonElement servers = prm.get("authorization_servers");
		if (servers == null || !servers.isJsonArray()) {
			throw error("Protected resource metadata has no 'authorization_servers' array", args("oauth_protected_resource_metadata", prm));
		}
		JsonArray arr = servers.getAsJsonArray();
		if (arr.isEmpty()) {
			throw error("'authorization_servers' is empty; at least one authorization server is required", args("oauth_protected_resource_metadata", prm));
		}
		JsonElement first = arr.get(0);
		if (!first.isJsonPrimitive() || !first.getAsJsonPrimitive().isString() || OIDFJSON.getString(first).isEmpty()) {
			throw error("'authorization_servers' entries must be non-empty issuer identifier strings", args("authorization_servers", arr));
		}
		String issuer = OIDFJSON.getString(first);
		if (!issuer.startsWith("https://") && !issuer.startsWith("http://")) {
			throw error("Authorization server issuer is not an http(s) URL", args("issuer", issuer));
		}
		if (issuer.contains("?") || issuer.contains("#")) {
			throw error("Authorization server issuer must not contain a query or fragment (RFC 8414 §2)", args("issuer", issuer));
		}
		env.putString("mcp_authorization_server_issuer", issuer);
		if (arr.size() > 1) {
			log("Protected resource metadata lists more than one authorization server; this test uses the first", args("authorization_servers", arr));
		}
		logSuccess("Protected resource metadata identifies this MCP server and names an authorization server",
			args("resource", resource, "authorization_server", issuer));
		return env;
	}
}
