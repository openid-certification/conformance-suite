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

/**
 * Builds the `client` object the suite's authorization-server conditions expect from the
 * pre-registered client in the test configuration (`client.client_id`, `client.redirect_uri` or
 * `client.redirect_uris`, optional `client.jwks` for private_key_jwt).
 *
 * MCP-AUTHZ-client-registration leaves the registration mechanism open (pre-registration, CIMD,
 * dynamic registration); this placeholder covers pre-registration. The Client ID Metadata Document
 * path is added by a later building block.
 *
 * MCP-AUTHZ-SEC-open-redirection: "Authorization servers MUST validate exact redirect URIs against
 * pre-registered values" - hence a redirect URI is mandatory here.
 */
public class ExtractMcpClientRegistrationFromConfig extends AbstractCondition {

	@Override
	@PreEnvironment(required = "config")
	@PostEnvironment(required = "client")
	public Environment evaluate(Environment env) {
		JsonElement section = env.getElementFromObject("config", "client");
		if (section == null || !section.isJsonObject()) {
			throw error("The test configuration has no 'client' section describing the pre-registered MCP client");
		}
		JsonObject client = section.getAsJsonObject().deepCopy();
		String clientId = env.getString("config", "client.client_id");
		if (Strings.isNullOrEmpty(clientId)) {
			throw error("client.client_id is missing from the test configuration");
		}
		JsonArray redirectUris = new JsonArray();
		JsonElement uris = client.get("redirect_uris");
		if (uris != null && uris.isJsonArray()) {
			for (JsonElement e : uris.getAsJsonArray()) {
				if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
					throw error("client.redirect_uris must contain only strings", args("redirect_uris", uris));
				}
				redirectUris.add(OIDFJSON.getString(e));
			}
		}
		String single = env.getString("config", "client.redirect_uri");
		if (!Strings.isNullOrEmpty(single)) {
			redirectUris.add(single);
		}
		if (redirectUris.isEmpty()) {
			throw error("The test configuration registers no redirect URI for the client (client.redirect_uri or client.redirect_uris); exact redirect URI matching requires one");
		}
		client.add("redirect_uris", redirectUris);
		env.putObject("client", client);
		logSuccess("Registered the MCP client from the test configuration", args("client_id", clientId, "redirect_uris", redirectUris));
		return env;
	}
}
