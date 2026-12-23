package net.openid.conformance.mcp.condition;

import com.google.common.base.Strings;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.util.OAuthUriUtil;
import net.openid.conformance.testmodule.OIDFJSON;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.net.URI;
import java.security.KeyManagementException;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.UnrecoverableKeyException;
import java.security.cert.CertificateException;
import java.security.spec.InvalidKeySpecException;
import java.util.ArrayList;
import java.util.List;

/**
 * Discovers the authorization server metadata for `mcp_authorization_server_issuer` and stores it
 * as `server` (the key the suite's OAuth client conditions read), plus `discovery_endpoint_response`.
 *
 * MCP-DISCOVERY-authorization-server-metadata-discovery: "clients MUST attempt multiple well-known
 * endpoints". With a path component, in order: `/.well-known/oauth-authorization-server/<path>`,
 * `/.well-known/openid-configuration/<path>`, `<issuer>/.well-known/openid-configuration`. Without a
 * path: `/.well-known/oauth-authorization-server`, `/.well-known/openid-configuration`.
 * "the issuer value in the document MUST be identical to the issuer identifier used to construct
 * the well-known URL. If they differ, the client MUST NOT use the metadata." (RFC 8414 §3.3)
 */
public class DiscoverMcpAuthorizationServerMetadata extends AbstractCondition {

	@Override
	@PreEnvironment(strings = "mcp_authorization_server_issuer")
	@PostEnvironment(required = {"server", "discovery_endpoint_response"})
	public Environment evaluate(Environment env) {
		String issuer = env.getString("mcp_authorization_server_issuer");
		List<String> candidates = candidateUrls(issuer);
		List<JsonObject> attempts = new ArrayList<>();

		for (String url : candidates) {
			JsonObject attempt = new JsonObject();
			attempt.addProperty("url", url);
			attempts.add(attempt);
			try {
				RestTemplate restTemplate = createRestTemplateWithCache(env);
				restTemplate.setErrorHandler(new DefaultResponseErrorHandler() {
					@Override
					public boolean hasError(ClientHttpResponse response) {
						return false;
					}
				});
				ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.GET, null, String.class);
				attempt.addProperty("status", response.getStatusCode().value());
				if (!HttpStatus.OK.equals(response.getStatusCode())) {
					continue;
				}
				String body = response.getBody();
				if (Strings.isNullOrEmpty(body)) {
					attempt.addProperty("error", "empty body");
					continue;
				}
				JsonObject metadata;
				try {
					metadata = JsonParser.parseString(body).getAsJsonObject();
				} catch (JsonSyntaxException | IllegalStateException e) {
					throw error("Authorization server metadata is not a JSON object", e, args("url", url, "body", body));
				}
				JsonElement docIssuer = metadata.get("issuer");
				if (!OIDFJSON.isString(docIssuer) || !OIDFJSON.getString(docIssuer).equals(issuer)) {
					throw error("The issuer in the authorization server metadata is not identical to the issuer used to construct the well-known URL; the metadata must not be used",
						args("url", url, "expected_issuer", issuer, "issuer", docIssuer, "metadata", metadata));
				}
				env.putObject("discovery_endpoint_response", convertResponseForEnvironment("discovery", response));
				env.putObject("server", metadata);
				logSuccess("Fetched and validated the authorization server metadata", args("url", url, "issuer", issuer, "server", metadata, "attempts", attempts));
				return env;
			} catch (UnrecoverableKeyException | KeyManagementException | CertificateException | InvalidKeySpecException | NoSuchAlgorithmException | KeyStoreException | IOException e) {
				throw error("Error creating HTTP client", e);
			} catch (RestClientException e) {
				attempt.addProperty("error", e.getMessage());
			}
		}
		throw error("Authorization server metadata was not found at any of the well-known locations the specification requires clients to try",
			args("issuer", issuer, "attempts", attempts));
	}

	public static List<String> candidateUrls(String issuer) {
		String stripped = OAuthUriUtil.stripTrailingSlash(issuer);
		URI uri = URI.create(stripped);
		String path = uri.getRawPath();
		boolean hasPath = !Strings.isNullOrEmpty(path) && !path.equals("/");
		List<String> urls = new ArrayList<>();
		urls.add(OAuthUriUtil.generateWellKnownUrlForPath(stripped, "oauth-authorization-server"));
		urls.add(OAuthUriUtil.generateWellKnownUrlForPath(stripped, "openid-configuration"));
		if (hasPath) {
			urls.add(stripped + "/.well-known/openid-configuration");
		}
		return urls;
	}
}
