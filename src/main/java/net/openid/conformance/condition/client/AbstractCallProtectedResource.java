package net.openid.conformance.condition.client;

import com.google.common.base.Strings;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.testmodule.Environment;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.security.KeyManagementException;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.UnrecoverableKeyException;
import java.security.cert.CertificateException;
import java.security.spec.InvalidKeySpecException;
import java.util.Collections;
import java.util.List;

public abstract class AbstractCallProtectedResource extends AbstractCondition {

	protected String getAccessToken(Environment env) {

		String accessToken = env.getString("access_token", "value");
		if (Strings.isNullOrEmpty(accessToken)) {
			throw error("Access token not found");
		}

		String tokenType = env.getString("access_token", "type");
		if (Strings.isNullOrEmpty(tokenType)) {
			throw error("Token type not found");
		} else if (!tokenType.equalsIgnoreCase("Bearer")) {
			throw error("Access token is not a bearer token", args("token_type", tokenType));
		}

		return accessToken;
	}

	protected String getUri(Environment env) {

		String resourceUri = env.getString("protected_resource_url");

		if (Strings.isNullOrEmpty(resourceUri)){
			throw error("Missing Resource URL");
		}

		return resourceUri;
	}

	protected HttpMethod getMethod(Environment env) {

		HttpMethod resourceMethod = HttpMethod.GET;
		String configuredMethod = env.getString("resource", "resourceMethod");
		if (!Strings.isNullOrEmpty(configuredMethod)) {
			resourceMethod = HttpMethod.valueOf(configuredMethod);
		}

		return resourceMethod;
	}

	protected HttpHeaders getHeaders(Environment env) {

		return new HttpHeaders();
	}

	protected boolean treatAllHttpStatusAsSuccess() {
		return false;
	}

	protected MediaType getContentType(Environment env) {

		return MediaType.APPLICATION_FORM_URLENCODED;
	}

	protected List<MediaType> getAcceptContentType(Environment env) {
		return Collections.singletonList(MediaType.APPLICATION_JSON);
	}

	protected Object getBody(Environment env) {
		String requestEntity = env.getString("resource_request_entity");
		return requestEntity;
	}

	/**
	 * Whether {@link #getUri} returns a URL that is already percent-encoded. Such a URL is sent as it is;
	 * otherwise RestTemplate encodes it, which would turn an encoded "%2B" into "%252B".
	 */
	protected boolean isUriAlreadyEncoded() {
		return false;
	}

	protected Environment callProtectedResource(Environment env) {
		String uri = getUri(env);
		URI encodedUri = null;
		if (isUriAlreadyEncoded()) {
			try {
				encodedUri = new URI(uri);
			} catch (URISyntaxException e) {
				throw error("The protected resource URL is not a valid URI", e, args("url", uri));
			}
		}

		try {
			RestTemplate restTemplate = createRestTemplate(env);

			if (treatAllHttpStatusAsSuccess()) {
				restTemplate.setErrorHandler(new DefaultResponseErrorHandler() {
					@Override
					public boolean hasError(ClientHttpResponse response) throws IOException {
						// Treat all http status codes as 'not an error', so spring never throws an exception due to the http
						// status code meaning the rest of our code can handle http status codes how it likes
						return false;
					}
				});
			}

			HttpMethod method = getMethod(env);
			HttpHeaders headers = getHeaders(env);

			if (headers.getAccept().isEmpty()) {
				headers.setAccept(getAcceptContentType(env));
			}

			if ((HttpMethod.POST.equals(method)
				|| HttpMethod.PUT.equals(method)
				|| HttpMethod.PATCH.equals(method))
				&& headers.getContentType() == null) {
				// See https://bitbucket.org/openid/connect/issues/1137/is-content-type-application-x-www-form
				headers.setContentType(getContentType(env));
			}

			HttpEntity<?> request = new HttpEntity<>(getBody(env), headers);

			ResponseEntity<String> response = encodedUri != null
				? restTemplate.exchange(encodedUri, method, request, String.class)
				: restTemplate.exchange(uri, method, request, String.class);
			JsonObject responseCode = new JsonObject();
			responseCode.addProperty("code", response.getStatusCode().value());
			String responseBody = response.getBody();
			JsonObject responseHeaders = mapToJsonObject(response.getHeaders(), true);
			JsonObject fullResponse;

			if (requireJsonResponseBody()) {
				fullResponse = convertJsonResponseForEnvironment("resource", response, allowJsonParseFailure());
			} else {
				fullResponse = convertResponseForEnvironment("resource", response);
			}

			return handleClientResponse(env, responseCode, responseBody, responseHeaders, fullResponse);
		} catch (RestClientResponseException e) {
			return handleClientResponseException(env, e);
		} catch (UnrecoverableKeyException | KeyManagementException | CertificateException | InvalidKeySpecException | NoSuchAlgorithmException | KeyStoreException | IOException e) {
			throw error("Error creating HTTP client", e);
		} catch (RestClientException e) {
			String msg = "Call to protected resource " + uri + " failed";
			if (e.getCause() != null) {
				msg += " - " +e.getCause().getMessage();
			}
			throw error(msg, e);
		}
	}

	protected boolean requireJsonResponseBody() {
		return false;
	}

	/**
	 * Only meaningful when {@link #requireJsonResponseBody()} is true. When set, a missing or unparseable
	 * body leaves body_json unset instead of failing the condition, so that {@link #handleClientResponse}
	 * still runs and a separate condition can report the problem at the severity the caller chose. Needed
	 * wherever the response may legitimately have no JSON body - e.g. a bodyless 401 carrying a DPoP
	 * use_dpop_nonce challenge (RFC9449-8.2).
	 */
	protected boolean allowJsonParseFailure() {
		return false;
	}

	protected abstract Environment handleClientResponse(Environment env, JsonObject responseCode, String responseBody, JsonObject responseHeaders, JsonObject fullResponse);

	protected Environment handleClientResponseException(Environment env, RestClientResponseException e) {
		throw error("Unexpected error from the resource endpoint", args("code", e.getStatusCode().value(), "status", e.getStatusText()));
	}
}
