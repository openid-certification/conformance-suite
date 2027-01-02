package net.openid.conformance.runner;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** What a test receives through this filter is covered by {@link TestDispatcher_UnitTest}. */
public class RawRequestBodyFilter_UnitTest {

	private static final byte[] BODY = "a=1".getBytes(StandardCharsets.UTF_8);

	private final MockFilterChain chain = new MockFilterChain();

	private MockHttpServletRequest filter(String path) throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
		request.setContentType("application/x-www-form-urlencoded");
		request.setContent(BODY);
		request.addParameter("a", "1");
		new RawRequestBodyFilter().doFilter(request, new MockHttpServletResponse(), chain);
		return request;
	}

	@Test
	public void keepsTheBodyAndHidesTheParametersOfARequestToATest() throws Exception {
		MockHttpServletRequest request = filter("/test/id/token");

		assertThat(RawRequestBodyFilter.getBody(request)).isEqualTo(BODY);
		assertThat(chain.getRequest().getParameterMap()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = {"/api/plan", "/login/ott", "/login/oauth2/code/gitlab", "/logout", "/plans.html"})
	public void leavesOtherRequestsAlone(String path) throws Exception {
		MockHttpServletRequest request = filter(path);

		assertThat(chain.getRequest()).isSameAs(request);
		assertThat(((HttpServletRequest) chain.getRequest()).getParameter("a")).isEqualTo("1");
		assertThat(request.getInputStream().readAllBytes()).isEqualTo(BODY);
	}
}
