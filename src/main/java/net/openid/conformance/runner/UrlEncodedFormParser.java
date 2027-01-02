package net.openid.conformance.runner;

import org.apache.tomcat.util.http.InvalidParameterException;
import org.apache.tomcat.util.http.Parameters;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;

/**
 * Strict parser for application/x-www-form-urlencoded data, for query strings and form bodies. It uses Tomcat's
 * own parser, so the test endpoints accept and reject the same input as any other URL of the suite.
 */
final class UrlEncodedFormParser {

	static final int MAX_PARAMETERS = 1000;

	private UrlEncodedFormParser() {
	}

	/**
	 * @return the decoded parameters in the order their names first appear; one without a value has the value ""
	 * @throws InvalidParameterException for an invalid percent-encoding, bytes that are not UTF-8, a parameter
	 *                                   without a name or too many parameters
	 */
	static MultiValueMap<String, String> parse(byte[] encoded) {
		Parameters parameters = new Parameters();
		parameters.setCharset(StandardCharsets.UTF_8);
		parameters.setLimit(MAX_PARAMETERS);
		// Tomcat decodes in place, so give it a copy
		parameters.processParameters(encoded.clone(), 0, encoded.length);

		MultiValueMap<String, String> result = new LinkedMultiValueMap<>();
		for (String name : Collections.list(parameters.getParameterNames())) {
			result.put(name, List.of(parameters.getParameterValues(name)));
		}
		return result;
	}

	/** @param queryString the query string as sent, or null if there is none */
	static MultiValueMap<String, String> parse(String queryString) {
		return queryString == null ? new LinkedMultiValueMap<>() : parse(queryString.getBytes(StandardCharsets.UTF_8));
	}
}
