package net.openid.conformance.mcp.condition;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.mcp.variant.McpResourceMetadataLocation;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.util.OAuthUriUtil;

import java.util.Arrays;

/**
 * Generates the documents the suite serves when it acts as an MCP server plus its authorization
 * server: the Protected Resource Metadata (RFC 9728 §2), the authorization server metadata
 * (RFC 8414 §2) and the URLs of the endpoints.
 *
 * Spec facts enforced in what is generated:
 * - MCP-DISCOVERY-authorization-server-location: PRM MUST include `authorization_servers` with ≥1 entry.
 * - MCP-AUTHZ-SEC-authorization-code-protection: AS metadata MUST advertise `code_challenge_methods_supported` containing S256.
 * - MCP-AUTHZ-authorization-response-validation: AS SHOULD advertise `authorization_response_iss_parameter_supported`.
 * - MCP-AUTHZ-canonical-server-uri: the PRM `resource` is the canonical MCP endpoint URI (no trailing slash, no fragment).
 *
 * The issuer is the test's own base URL plus a path segment, so the metadata lives at the
 * path-insertion well-known URLs (RFC 8414 §3.1, RFC 9728 §3) that TestDispatcher already routes
 * by alias; nothing is published at the host root.
 */
public class GenerateMcpServerDocuments extends AbstractCondition {

	public static final String PRM_KEY = "mcp_protected_resource_metadata";
	public static final String MCP_ENDPOINT_PATH = "mcp";
	/** Non-well-known PRM path used by the resource_metadata_only variant. */
	public static final String PRM_ALTERNATE_PATH = "resource-metadata.json";
	/** Path component appended to the test's base URL to form the issuer. */
	public static final String ISSUER_PATH_SEGMENT = "as";

	private static final String[] SCOPES = {"mcp:tools", "mcp:tools:write"};

	private static JsonArray array(String... values) {
		JsonArray array = new JsonArray();
		for (String value : values) {
			array.add(value);
		}
		return array;
	}

	@Override
	@PreEnvironment(required = "server_public_jwks", strings = {"base_url", "mcp_resource_metadata_location"})
	@PostEnvironment(required = {PRM_KEY, "server"},
		strings = {"issuer", "mcp_endpoint_url", "resource_metadata_url", "scopes_supported", "mcp_required_scope"})
	public Environment evaluate(Environment env) {
		String baseUrl = OAuthUriUtil.stripTrailingSlash(env.getString("base_url"));

		McpResourceMetadataLocation prmLocation = prmLocation(env);

		// The MCP endpoint is at the test's own base URL; the canonical URI has no trailing slash
		// and no fragment (MCP-AUTHZ-canonical-server-uri, RFC 8707 §2).
		String mcpEndpoint = baseUrl + "/" + MCP_ENDPOINT_PATH;

		// The issuer has a path component, so the client must use the path-insertion form
		// /.well-known/oauth-authorization-server/{path} (RFC 8414 §3.1).
		String issuer = baseUrl + "/" + ISSUER_PATH_SEGMENT;
		// Endpoints always live under the test's base URL so TestDispatcher routes them here.
		String authorizationEndpoint = baseUrl + "/authorize";
		String tokenEndpoint = baseUrl + "/token";
		String jwksUri = baseUrl + "/jwks";

		String resourceMetadataUrl;
		if (prmLocation == McpResourceMetadataLocation.WELL_KNOWN) {
			// path-based well-known for the MCP endpoint path (RFC 9728 §3)
			resourceMetadataUrl = OAuthUriUtil.generateWellKnownUrlForPath(mcpEndpoint, "oauth-protected-resource");
		} else {
			resourceMetadataUrl = baseUrl + "/" + PRM_ALTERNATE_PATH;
		}

		JsonObject prm = new JsonObject();
		prm.addProperty("resource", mcpEndpoint);
		prm.add("authorization_servers", array(issuer));
		prm.add("scopes_supported", array(SCOPES));
		prm.add("bearer_methods_supported", array("header"));
		prm.addProperty("resource_name", "OpenID Foundation conformance suite MCP test server (test data)");

		JsonObject server = new JsonObject();
		server.addProperty("issuer", issuer);
		server.addProperty("authorization_endpoint", authorizationEndpoint);
		server.addProperty("token_endpoint", tokenEndpoint);
		server.addProperty("jwks_uri", jwksUri);
		server.add("response_types_supported", array("code"));
		server.add("response_modes_supported", array("query"));
		server.add("grant_types_supported", array("authorization_code", "refresh_token"));
		server.add("code_challenge_methods_supported", array("S256"));
		server.add("scopes_supported", array(SCOPES));
		server.add("token_endpoint_auth_methods_supported", array("none", "private_key_jwt"));
		server.add("token_endpoint_auth_signing_alg_values_supported", array("ES256", "RS256", "PS256", "EdDSA"));
		server.addProperty("authorization_response_iss_parameter_supported", true);
		server.add("subject_types_supported", array("public"));
		server.add("id_token_signing_alg_values_supported", array("ES256", "RS256"));

		env.putObject(PRM_KEY, prm);
		env.putObject("server", server);
		env.putString("issuer", issuer);
		env.putString("mcp_endpoint_url", mcpEndpoint);
		env.putString("resource_metadata_url", resourceMetadataUrl);
		env.putString("scopes_supported", String.join(" ", SCOPES));
		// the scope the suite's MCP server demands in its WWW-Authenticate challenge
		env.putString("mcp_required_scope", SCOPES[0]);

		logSuccess("Generated the MCP server's protected resource metadata and authorization server metadata",
			args("mcp_endpoint", mcpEndpoint,
				"resource_metadata_url", resourceMetadataUrl,
				"protected_resource_metadata", prm,
				"server", server));
		return env;
	}

	/** The module stores the selected variant value as a string (its toString form) before calling. */
	private McpResourceMetadataLocation prmLocation(Environment env) {
		String v = env.getString("mcp_resource_metadata_location");
		return Arrays.stream(McpResourceMetadataLocation.values()).filter(f -> f.toString().equals(v)).findFirst()
			.orElseThrow(() -> error("Unknown resource metadata location", args("mcp_resource_metadata_location", v)));
	}
}
