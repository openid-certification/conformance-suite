package net.openid.conformance.condition.client;

import net.openid.conformance.testmodule.Environment;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.ResponseErrorHandler;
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
import java.util.List;

/**
 * General utility class for calling endpoints and returning the full response
 */
public abstract class AbstractCallEndpointWithGet extends AbstractCallEndpoint {

	/**
	 * Fetches the URL exactly as given: it is sent as a {@link URI} so that RestTemplate does not
	 * percent-encode it again, which would turn an encoded query parameter value's "%2F" into "%252F".
	 */
	protected Environment callEndpointWithGet(Environment env, ResponseErrorHandler errorHandler, List<MediaType> acceptHeader, String endpointUri, String endpointName, String responseEnvironmentKey) {
		this.endpointName = endpointUri;
		this.responseEnvironmentKey = responseEnvironmentKey;

		URI endpoint;
		try {
			endpoint = new URI(endpointUri);
		} catch (URISyntaxException e) {
			throw error("The URL to fetch is not a valid URI", e, args("url", endpointUri));
		}

		try {
			RestTemplate restTemplate = createRestTemplate(env);

			if (null != errorHandler) {
				restTemplate.setErrorHandler(errorHandler);
			}

			HttpHeaders headers = new HttpHeaders();
			headers.setAccept(acceptHeader);

			HttpEntity<?> entity = new HttpEntity<>(headers);

			try {

				ResponseEntity<String> response = restTemplate.exchange(endpoint, HttpMethod.GET, entity, String.class);
				addFullResponse(env, response);

			} catch (RestClientResponseException e) {
				return handleRestClientResponseException(env, e);
			} catch (RestClientException e) {
				return handleClientException(env, e);
			}

			logSuccess("Got " + endpointName + " response", env.getObject(responseEnvironmentKey));
			return env;
		} catch (UnrecoverableKeyException | KeyManagementException | CertificateException | InvalidKeySpecException |
				 NoSuchAlgorithmException | KeyStoreException | IOException e) {
			throw error("Error creating HTTP Client", e);
		}
	}
}
