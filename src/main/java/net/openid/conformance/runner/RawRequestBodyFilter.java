package net.openid.conformance.runner;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.Part;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;

/**
 * Keeps the body of a request to a test exactly as the client sent it, for {@link TestDispatcher}.
 *
 * <p>Filters of Spring Security and Spring MVC ask every request for its parameters. That makes the container read
 * and parse a form body, after which the original is gone, and answer a malformed body or query string with an
 * error before the test sees the request. So this filter runs first, reads the body, and makes a request to a test
 * look as if it has no parameters and no body. TestDispatcher parses the query string and the body itself.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RawRequestBodyFilter extends OncePerRequestFilter {

	/** The largest body a test is given, the same as Tomcat's default limit for a form. */
	static final int MAX_BODY_SIZE = 2 * 1024 * 1024;

	/** Matches the same paths as the mapping of {@link TestDispatcher#handle}, in the same way. */
	private static final RequestMatcher TEST_REQUESTS = new OrRequestMatcher(
		PathPatternRequestMatcher.withDefaults().matcher(TestDispatcher.TEST_PATH + "**"),
		PathPatternRequestMatcher.withDefaults().matcher(TestDispatcher.TEST_MTLS_PATH + "**"),
		PathPatternRequestMatcher.withDefaults().matcher(TestDispatcher.WELL_KNOWN + "**"));

	private static final String BODY_ATTRIBUTE = RawRequestBodyFilter.class.getName() + ".body";

	/**
	 * @return the body as sent, empty if there is none; longer than {@link #MAX_BODY_SIZE} if it is too large, in
	 * which case it is not complete
	 */
	static byte[] getBody(HttpServletRequest request) {
		return (byte[]) request.getAttribute(BODY_ATTRIBUTE);
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !TEST_REQUESTS.matches(request);
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
		throws ServletException, IOException {
		request.setAttribute(BODY_ATTRIBUTE, request.getInputStream().readNBytes(MAX_BODY_SIZE + 1));
		filterChain.doFilter(new ConsumedRequest(request), response);
	}

	private static class ConsumedRequest extends HttpServletRequestWrapper {

		ConsumedRequest(HttpServletRequest request) {
			super(request);
		}

		@Override
		public Map<String, String[]> getParameterMap() {
			return Map.of();
		}

		@Override
		public Enumeration<String> getParameterNames() {
			return Collections.emptyEnumeration();
		}

		@Override
		public String[] getParameterValues(String name) {
			return null;
		}

		@Override
		public String getParameter(String name) {
			return null;
		}

		/** Always at its end, so that no filter reads what is left of a body that is too large. */
		@Override
		public ServletInputStream getInputStream() {
			return new ServletInputStream() {
				@Override
				public int read() {
					return -1;
				}

				@Override
				public boolean isFinished() {
					return true;
				}

				@Override
				public boolean isReady() {
					return true;
				}

				@Override
				public void setReadListener(ReadListener listener) {
					throw new UnsupportedOperationException();
				}
			};
		}

		@Override
		public BufferedReader getReader() {
			return new BufferedReader(Reader.nullReader());
		}

		@Override
		public Collection<Part> getParts() {
			return List.of();
		}

		@Override
		public Part getPart(String name) {
			return null;
		}
	}
}
