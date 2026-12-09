package net.openid.conformance.security;

import com.google.gson.JsonObject;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Answers an anonymous request from a client that cannot complete a browser login, such as a
 * wallet, a script or curl, with a 401 and a JSON body. The answer is the same whether or not
 * anything is served at the path, so the body covers both cases: it names the login page and
 * says where the endpoints that need no login are, for a client that meant to fetch metadata
 * and got the path wrong.
 *
 * <p>The response carries no {@code WWW-Authenticate} challenge: the pages are reached with a
 * session cookie from an OIDC login, which no HTTP authentication scheme describes.
 */
public class LoginRequiredEntryPoint implements AuthenticationEntryPoint {

	private final String body;

	/**
	 * @param baseUrl the suite's base URL, without a trailing slash
	 */
	public LoginRequiredEntryPoint(String baseUrl) {
		JsonObject obj = new JsonObject();
		obj.addProperty("error", "Unauthorized");
		obj.addProperty("message", "This path either does not exist or is a page that needs a browser login."
			+ " Test endpoints and their metadata need no login and are served under "
			+ baseUrl + "/test/ and " + baseUrl + "/.well-known/.");
		obj.addProperty("login_url", baseUrl + "/login.html");
		body = obj.toString();
	}

	@Override
	public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException authException) throws IOException {
		response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		response.getWriter().print(body);
		response.flushBuffer();
	}
}
