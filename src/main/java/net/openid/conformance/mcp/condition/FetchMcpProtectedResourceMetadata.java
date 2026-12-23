package net.openid.conformance.mcp.condition;

import com.google.common.base.Strings;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.util.OAuthUriUtil;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
 * Fetches the MCP server's RFC 9728 protected resource metadata into `oauth_protected_resource_metadata`
 * (the key the suite's existing PRM conditions use) and records the URL used in
 * `mcp_resource_metadata_url`.
 *
 * MCP-DISCOVERY-protected-resource-metadata-discovery-requirements: clients "MUST ... use the
 * resource metadata URL from the parsed WWW-Authenticate headers when present; otherwise, they
 * MUST fall back to constructing and requesting the well-known URIs in the order listed above":
 * first `/.well-known/oauth-protected-resource/<mcp path>`, then
 * `/.well-known/oauth-protected-resource` at the root.
 *
 * RFC 9728 §3.3: the `resource` value in the document must match the protected resource identifier.
 */
public class FetchMcpProtectedResourceMetadata extends AbstractCondition {

	@Override
	@PreEnvironment(required = ExtractMcpWwwAuthenticateChallenge.KEY, strings = "mcp_endpoint_url")
	@PostEnvironment(required = "oauth_protected_resource_metadata", strings = "mcp_resource_metadata_url")
	public Environment evaluate(Environment env) {
		String headerUrl = env.getString(ExtractMcpWwwAuthenticateChallenge.KEY, "params.resource_metadata");
		String mcpEndpoint = env.getString("mcp_endpoint_url");

		List<String> candidates = new ArrayList<>();
		if (!Strings.isNullOrEmpty(headerUrl)) {
			candidates.add(headerUrl);
		} else {
			String pathBased = OAuthUriUtil.generateWellKnownUrlForPath(OAuthUriUtil.stripTrailingSlash(mcpEndpoint), "oauth-protected-resource");
			URI u = URI.create(mcpEndpoint);
			String root = u.getScheme() + "://" + u.getRawAuthority() + "/.well-known/oauth-protected-resource";
			candidates.add(pathBased);
			if (!root.equals(pathBased)) {
				candidates.add(root);
			}
		}

		List<JsonObject> attempts = new ArrayList<>();
		for (String url : candidates) {
			JsonObject attempt = new JsonObject();
			attempt.addProperty("url", url);
			attempts.add(attempt);
			try {
				RestTemplate restTemplate = createRestTemplateWithCache(env);
				restTemplate.setErrorHandler(new DefaultResponseErrorHandler() {
					@Override
					public boolean hasError(org.springframework.http.client.ClientHttpResponse response) {
						return false;
					}
				});
				ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.GET, null, String.class);
				attempt.addProperty("status", response.getStatusCode().value());
				if (!HttpStatus.OK.equals(response.getStatusCode())) {
					if (!Strings.isNullOrEmpty(headerUrl)) {
						throw error("The protected resource metadata URL advertised in WWW-Authenticate did not return 200",
							args("url", url, "status", response.getStatusCode().value()));
					}
					continue;
				}
				String body = response.getBody();
				if (Strings.isNullOrEmpty(body)) {
					throw error("Protected resource metadata response has an empty body", args("url", url));
				}
				JsonObject prm;
				try {
					prm = JsonParser.parseString(body).getAsJsonObject();
				} catch (JsonSyntaxException | IllegalStateException e) {
					throw error("Protected resource metadata is not a JSON object", e, args("url", url, "body", body));
				}
				env.putObject("oauth_protected_resource_metadata", prm);
				env.putString("mcp_resource_metadata_url", url);
				logSuccess("Fetched the protected resource metadata", args("url", url, "from_www_authenticate", !Strings.isNullOrEmpty(headerUrl),
					"oauth_protected_resource_metadata", prm, "attempts", attempts));
				return env;
			} catch (UnrecoverableKeyException | KeyManagementException | CertificateException | InvalidKeySpecException | NoSuchAlgorithmException | KeyStoreException | IOException e) {
				throw error("Error creating HTTP client", e);
			} catch (RestClientException e) {
				attempt.addProperty("error", e.getMessage());
				if (!Strings.isNullOrEmpty(headerUrl)) {
					throw error("Fetching the protected resource metadata from the URL advertised in WWW-Authenticate failed", e, args("url", url));
				}
			}
		}
		throw error("Protected resource metadata was not found at any of the well-known locations the specification requires clients to try",
			args("attempts", attempts));
	}
}
