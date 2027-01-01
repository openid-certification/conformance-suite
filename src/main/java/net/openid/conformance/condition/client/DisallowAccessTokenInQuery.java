package net.openid.conformance.condition.client;

import com.google.common.base.Strings;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.util.OAuthUriUtil;
import org.apache.hc.core5.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClientResponseException;

import java.util.Map;

public class DisallowAccessTokenInQuery extends AbstractCallProtectedResource {

	@Override
	@PreEnvironment(required = { "access_token" }, strings = "protected_resource_url")
	public Environment evaluate(Environment env) {

		return callProtectedResource(env);
	}

	@Override
	protected HttpHeaders getHeaders(Environment env) {

		JsonObject requestHeaders = env.getObject("resource_endpoint_request_headers");
		HttpHeaders headers = headersFromJson(requestHeaders);

		return headers;
	}

	@Override
	protected String getUri(Environment env) {

		String accessToken = env.getString("access_token", "value");
		if (Strings.isNullOrEmpty(accessToken)) {
			throw error("Access token not found");
		}
		return OAuthUriUtil.appendFormUrlEncodedQuery(super.getUri(env), Map.of("access_token", accessToken));
	}

	@Override
	protected boolean isUriAlreadyEncoded() {
		return true;
	}

	@Override
	protected MediaType getContentType(Environment env) {
		String configuredContentType = env.getString("resource", "resourceMediaType");

		if (!Strings.isNullOrEmpty(configuredContentType)) {
			try {
				return MediaType.parseMediaType(configuredContentType);
			}
			catch (InvalidMediaTypeException e) {
			}
		}

		return super.getContentType(env);
	}

	@Override
	protected Object getBody(Environment env) {
		JsonElement requestBody = env.getElementFromObject("resource", "resourceRequestBody");

		if (requestBody != null) {
			return requestBody.toString();
		}

		return super.getBody(env);
	}

	@Override
	protected Environment handleClientResponse(Environment env, JsonObject responseCode, String responseBody, JsonObject responseHeaders, JsonObject fullResponse) {

		throw error("Got a successful response from the resource endpoint. An access denied error was expected, as the access token was supplied only in the URL query. Servers are not permitted to accept this for security reasons.", args("body", responseBody));
	}

	@Override
	protected Environment handleClientResponseException(Environment env, RestClientResponseException e) {

		HttpStatusCode statusCode = e.getStatusCode();
		if (statusCode.value() == HttpStatus.SC_BAD_REQUEST ||
			statusCode.value() == HttpStatus.SC_UNAUTHORIZED ||
			statusCode.value() == HttpStatus.SC_REQUEST_URI_TOO_LONG) {
			logSuccess("Resource server refused request", args("code", statusCode.value(), "status", e.getStatusText()));
			return env;
		} else {
			return super.handleClientResponseException(env, e);
		}
	}
}
