package net.openid.conformance.openid.client.logout;

import net.openid.conformance.info.TestInfoService;
import net.openid.conformance.logging.TestInstanceEventLog;
import org.htmlunit.BrowserVersion;
import org.htmlunit.MockWebConnection;
import org.htmlunit.WebClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.servlet.ModelAndView;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.net.URI;
import java.net.URL;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

class AbstractOIDCCClientLogoutTest_UnitTest {

	static class TestAbstractOIDCCClientLogoutTest extends AbstractOIDCCClientLogoutTest {
		TestAbstractOIDCCClientLogoutTest() {
			this("https://rp_frontchannel_logout_uri_request_url.com?alert('1')", "");
		}

		TestAbstractOIDCCClientLogoutTest(String frontchannelLogoutRequestUrl, String postLogoutRedirectUrl) {
			env.putString("base_url", "");
			env.putString("rp_frontchannel_logout_uri_request_url", frontchannelLogoutRequestUrl);
			env.putString("post_logout_redirect_uri_redirect", postLogoutRedirectUrl);
		}
	}

	@Test
	void createFrontChannelLogoutModelAndView_properly_escapes_the_rp_frontchannel_logout_uri_request_url() {
		TestInstanceEventLog eventLog = mock(TestInstanceEventLog.class);
		TestInfoService infoService = mock(TestInfoService.class);
		TestAbstractOIDCCClientLogoutTest test = new TestAbstractOIDCCClientLogoutTest();
		test.setProperties("UNIT-TEST", Map.of("", ""), eventLog, null, infoService, null, null);

		ModelAndView mav = (ModelAndView) test.createFrontChannelLogoutModelAndView(false);
		Map<String, Object> model = mav.getModel();

		assertEquals("https:\\/\\/rp_frontchannel_logout_uri_request_url.com?alert(\\'1\\')", model.get("rp_frontchannel_logout_uri"));
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void createFrontChannelLogoutModelAndView_page_requests_the_rp_frontchannel_logout_uri_request_url_unchanged(boolean isOPinit) throws Exception {
		String logoutRequestUrl = "https://rp.example.com/frontchannel_logout?iss=https://op.example.com/&sid=example-sid";
		TestInstanceEventLog eventLog = mock(TestInstanceEventLog.class);
		TestInfoService infoService = mock(TestInfoService.class);
		TestAbstractOIDCCClientLogoutTest test = new TestAbstractOIDCCClientLogoutTest(logoutRequestUrl, "");
		test.setProperties("UNIT-TEST", Map.of("", ""), eventLog, null, infoService, null, null);

		ModelAndView mav = (ModelAndView) test.createFrontChannelLogoutModelAndView(isOPinit);

		assertEquals(List.of(logoutRequestUrl), getUrlsRequestedFromRpByPage(renderTemplate(mav), 0));
	}

	@Test
	void createFrontChannelLogoutModelAndView_properly_escapes_the_post_logout_redirect_uri_redirect() {
		TestInstanceEventLog eventLog = mock(TestInstanceEventLog.class);
		TestInfoService infoService = mock(TestInfoService.class);
		TestAbstractOIDCCClientLogoutTest test = new TestAbstractOIDCCClientLogoutTest("https://rp.example.com/frontchannel_logout", "https://rp.example.com/post_logout?alert('1')");
		test.setProperties("UNIT-TEST", Map.of("", ""), eventLog, null, infoService, null, null);

		ModelAndView mav = (ModelAndView) test.createFrontChannelLogoutModelAndView(false);
		Map<String, Object> model = mav.getModel();

		assertEquals("https:\\/\\/rp.example.com\\/post_logout?alert(\\'1\\')", model.get("post_logout_redirect_uri_redirect"));
	}

	@Test
	void createFrontChannelLogoutModelAndView_page_redirects_to_the_post_logout_redirect_uri_redirect_unchanged() throws Exception {
		String logoutRequestUrl = "https://rp.example.com/frontchannel_logout";
		String postLogoutRedirectUrl = "https://rp.example.com/post_logout?foo=bar&state=example-state";
		TestInstanceEventLog eventLog = mock(TestInstanceEventLog.class);
		TestInfoService infoService = mock(TestInfoService.class);
		TestAbstractOIDCCClientLogoutTest test = new TestAbstractOIDCCClientLogoutTest(logoutRequestUrl, postLogoutRedirectUrl);
		test.setProperties("UNIT-TEST", Map.of("", ""), eventLog, null, infoService, null, null);

		ModelAndView mav = (ModelAndView) test.createFrontChannelLogoutModelAndView(false);

		// the page waits 5 seconds before redirecting
		assertEquals(List.of(logoutRequestUrl, postLogoutRedirectUrl), getUrlsRequestedFromRpByPage(renderTemplate(mav), 15000));
	}

	private static String renderTemplate(ModelAndView mav) {
		ClassLoaderTemplateResolver templateResolver = new ClassLoaderTemplateResolver();
		templateResolver.setPrefix("templates/");
		templateResolver.setSuffix(".html");
		SpringTemplateEngine templateEngine = new SpringTemplateEngine();
		templateEngine.setTemplateResolver(templateResolver);
		return templateEngine.process(mav.getViewName(), new Context(Locale.ENGLISH, mav.getModel()));
	}

	private static List<String> getUrlsRequestedFromRpByPage(String html, long javaScriptTimeoutMillis) throws Exception {
		try (WebClient client = new WebClient(BrowserVersion.CHROME)) {
			URL pageUrl = URI.create("https://op.example.com/logout").toURL();
			MockWebConnection connection = new MockWebConnection();
			connection.setDefaultResponse("");
			connection.setResponse(pageUrl, html);
			client.setWebConnection(connection);

			client.getPage(pageUrl);
			client.waitForBackgroundJavaScript(javaScriptTimeoutMillis);

			return connection.getRequestedUrls().stream()
				.map(URL::toString)
				.filter(url -> url.startsWith("https://rp.example.com/"))
				.toList();
		}
	}
}
