package net.openid.conformance.util;

import org.springframework.web.util.UriUtils;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public class OAuthUriUtil {

	/**
	 * Appends request parameters to an endpoint URL as its query. Every character of a name or value
	 * outside the RFC 3986 unreserved set is percent-encoded, so a '+' is sent as "%2B" and a space as
	 * "%20". An application/x-www-form-urlencoded decoder (RFC 6749 section 4.1.1 and appendix B) reads
	 * a literal '+' as a space and a generic URI decoder does not, so the format's own '+' for a space is
	 * not used: this is the only encoding both decoders read back identically. A query already present
	 * on the endpoint URL is retained (RFC 6749 section 3.1), and the parameters go before any fragment.
	 * A null value is sent as a bare name. The URL itself is not parsed: wallet endpoints such as
	 * "openid4vp://" (OID4VP 1.0 section 13.1.2) are not valid java.net.URI values.
	 */
	public static String appendFormUrlEncodedQuery(String url, Map<String, String> parameters) {
		return appendFormUrlEncodedQuery(url, parameters, false);
	}

	/**
	 * As {@link #appendFormUrlEncodedQuery(String, Map)}, but with {@code spaceAsPlus} a space is written as "+",
	 * the other encoding RFC 6749 appendix B allows, to check the receiver decodes it as a space.
	 */
	public static String appendFormUrlEncodedQuery(String url, Map<String, String> parameters, boolean spaceAsPlus) {
		int fragmentStart = url.indexOf('#');
		String beforeFragment = fragmentStart == -1 ? url : url.substring(0, fragmentStart);
		String fragment = fragmentStart == -1 ? "" : url.substring(fragmentStart);
		StringBuilder sb = new StringBuilder(beforeFragment);
		if (!parameters.isEmpty()) {
			sb.append(querySeparator(beforeFragment));
			sb.append(formUrlEncodedQuery(parameters, spaceAsPlus));
		}
		sb.append(fragment);
		return sb.toString();
	}

	/**
	 * The parameters joined with '&' and without a leading '?', encoded as in
	 * {@link #appendFormUrlEncodedQuery}; for use as the fragment of a response_mode=fragment redirect.
	 */
	public static String formUrlEncodedQuery(Map<String, String> parameters) {
		return formUrlEncodedQuery(parameters, false);
	}

	private static String formUrlEncodedQuery(Map<String, String> parameters, boolean spaceAsPlus) {
		StringBuilder sb = new StringBuilder();
		for (Map.Entry<String, String> entry : parameters.entrySet()) {
			if (sb.length() > 0) {
				sb.append('&');
			}
			sb.append(formUrlEncode(entry.getKey(), spaceAsPlus));
			if (entry.getValue() != null) {
				sb.append('=');
				sb.append(formUrlEncode(entry.getValue(), spaceAsPlus));
			}
		}
		return sb.toString();
	}

	/** What joins a further parameter to a URL: nothing when it already ends in '?' or '&'. */
	private static String querySeparator(String url) {
		if (url.endsWith("?") || url.endsWith("&")) {
			return "";
		}
		return url.indexOf('?') == -1 ? "?" : "&";
	}

	private static String formUrlEncode(String value, boolean spaceAsPlus) {
		String encoded = formUrlEncode(value);
		return spaceAsPlus ? encoded.replace("%20", "+") : encoded;
	}

	private static String formUrlEncode(String value) {
		return UriUtils.encode(value, StandardCharsets.UTF_8);
	}

	/**
	 * Builds well-known metadata URLs for specs using the RFC 8414-style path
	 * insertion rule. This intentionally uses only {@link URI#getPath()}; callers
	 * that need query-component preservation must extend this helper before using it.
	 */
	public static String generateWellKnownUrlForPath(String issuer, String wellKnownTypePathComponent) {

		URI serverIssuerUri = URI.create(issuer);

		String portComponent = "";
		int port = serverIssuerUri.getPort();
		if (port != -1) {
			portComponent = ":" + port;
		}
		String wellKnownBaseUrl = serverIssuerUri.getScheme() + "://" + serverIssuerUri.getHost() + portComponent + "/.well-known";

		String newUrl = wellKnownBaseUrl + "/" + wellKnownTypePathComponent + serverIssuerUri.getPath();
		newUrl = stripTrailingSlash(newUrl);
		return newUrl;
	}

	public static String stripTrailingSlash(String path) {
		if (path != null && path.endsWith("/")) {
			return path.substring(0, path.length() - 1);
		}
		return path;
	}
}
