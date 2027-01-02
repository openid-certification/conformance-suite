package net.openid.conformance.runner;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import jakarta.servlet.MultipartConfigElement;
import net.openid.conformance.logging.EventLog;
import net.openid.conformance.openid.client.AbstractOIDCCClientTest;
import net.openid.conformance.testmodule.OIDFJSON;
import net.openid.conformance.testmodule.TestInterruptedException;
import net.openid.conformance.testmodule.TestModule;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServer;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.GsonHttpMessageConverter;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationCodeGrantFilter;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.filter.CharacterEncodingFilter;
import org.springframework.web.filter.FormContentFilter;
import org.springframework.web.multipart.support.StandardServletMultipartResolver;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Checks that a test module and its log get an incoming request as the client sent it. It runs in Tomcat, behind
 * the filters that ask for the request's parameters in the real application, because asking is what makes the
 * container parse the body; Spring's mock requests do not do that.
 */
public class TestDispatcher_UnitTest {

	private static final String TEST_ID = "testid";
	private static final String FORM = "application/x-www-form-urlencoded";

	private static final TestRunnerSupport support = mock(TestRunnerSupport.class);
	private static final EventLog eventLog = mock(EventLog.class);

	private static WebServer server;

	private AbstractOIDCCClientTest test;

	@EnableWebMvc
	static class WebConfig implements WebMvcConfigurer {
		@Override
		public void configureMessageConverters(HttpMessageConverters.ServerBuilder builder) {
			builder.withStringConverter(new StringHttpMessageConverter(StandardCharsets.UTF_8))
				.withJsonConverter(new GsonHttpMessageConverter());
		}
	}

	@BeforeAll
	static void startServer() {
		AnnotationConfigWebApplicationContext spring = new AnnotationConfigWebApplicationContext();
		spring.register(WebConfig.class, TestDispatcher.class);
		spring.addBeanFactoryPostProcessor(factory -> {
			factory.registerSingleton("support", support);
			factory.registerSingleton("eventLog", eventLog);
			factory.registerSingleton(DispatcherServlet.MULTIPART_RESOLVER_BEAN_NAME, new StandardServletMultipartResolver());
		});

		TomcatServletWebServerFactory tomcat = new TomcatServletWebServerFactory(0);
		tomcat.setAddress(InetAddress.getLoopbackAddress());
		ServletRegistrationBean<DispatcherServlet> dispatcher = new ServletRegistrationBean<>(new DispatcherServlet(spring), "/");
		dispatcher.setMultipartConfig(new MultipartConfigElement(""));
		server = tomcat.getWebServer(
			new FilterRegistrationBean<>(new RawRequestBodyFilter()),
			new FilterRegistrationBean<>(new CharacterEncodingFilter("UTF-8", true)),
			new FilterRegistrationBean<>(new FormContentFilter()),
			new FilterRegistrationBean<>(new OAuth2AuthorizationCodeGrantFilter(mock(ClientRegistrationRepository.class),
				mock(OAuth2AuthorizedClientRepository.class), mock(AuthenticationManager.class))),
			dispatcher);
		server.start();
	}

	@AfterAll
	static void stopServer() {
		server.stop();
		server.destroy();
	}

	@BeforeEach
	void setUpRunningTest() throws Exception {
		reset(support, eventLog);
		test = mock(AbstractOIDCCClientTest.class);
		when(test.getId()).thenReturn(TEST_ID);
		when(test.getName()).thenReturn("test-name");
		when(test.getOwner()).thenReturn(Map.of());
		when(test.getStatus()).thenReturn(TestModule.Status.WAITING);
		when(test.handleHttp(anyString(), any(), any(), any(), any())).thenReturn(ResponseEntity.ok("handled"));
		when(test.handleWebfingerRequest(anyString(), anyString(), anyString(), any())).thenReturn(ResponseEntity.ok("handled"));
		when(support.hasTestId(TEST_ID)).thenReturn(true);
		when(support.getRunningTestById(TEST_ID)).thenReturn(test);
	}

	private int send(String method, String query, String contentType, byte[] body) throws Exception {
		String response = sendTo("/test/" + TEST_ID + "/endpoint" + query, method, contentType, body);
		return statusOf(response);
	}

	private static int statusOf(String response) {
		return Integer.parseInt(response.split(" ", 3)[1]);
	}

	/** Sends the request over a plain socket, as HTTP client libraries refuse to send a malformed URL. */
	private String sendTo(String target, String method, String contentType, byte[] body, String... headers) throws Exception {
		try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), server.getPort())) {
			StringBuilder head = new StringBuilder(method).append(' ').append(target)
				.append(" HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n");
			if (contentType != null) {
				head.append("Content-Type: ").append(contentType).append("\r\n");
			}
			for (String header : headers) {
				head.append(header).append("\r\n");
			}
			if (body != null) {
				head.append("Content-Length: ").append(body.length).append("\r\n");
			}
			ByteArrayOutputStream request = new ByteArrayOutputStream();
			request.writeBytes(head.append("\r\n").toString().getBytes(StandardCharsets.US_ASCII));
			if (body != null) {
				request.writeBytes(body);
			}
			socket.getOutputStream().write(request.toByteArray());
			socket.getOutputStream().flush();
			return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private JsonObject requestReceivedByTest(String method, String query, String contentType, String body) throws Exception {
		return requestReceivedByTest(method, query, contentType, body == null ? null : body.getBytes(StandardCharsets.UTF_8));
	}

	private JsonObject requestReceivedByTest(String method, String query, String contentType, byte[] body) throws Exception {
		assertThat(send(method, query, contentType, body)).isEqualTo(200);
		ArgumentCaptor<JsonObject> requestParts = ArgumentCaptor.forClass(JsonObject.class);
		verify(test).handleHttp(anyString(), any(), any(), any(), requestParts.capture());

		ArgumentCaptor<Map<String, Object>> logged = ArgumentCaptor.captor();
		verify(eventLog, atLeastOnce()).log(anyString(), anyString(), anyMap(), logged.capture());
		Map<String, Object> incoming = logged.getAllValues().get(0);
		assertThat(incoming.get("incoming_body")).isEqualTo(requestParts.getValue().get("body"));
		assertThat(incoming.get("incoming_body_form_params")).isEqualTo(requestParts.getValue().get("body_form_params"));
		return requestParts.getValue();
	}

	@ParameterizedTest
	@CsvSource(quoteCharacter = '`', delimiter = '|', value = {
		"POST  |        | code=x%2By%26z%3Dw%25 | {\"code\":\"x+y&z=w%\"}",
		"POST  | ?q=1   | code=x%2By%26z%3Dw%25 | {\"code\":\"x+y&z=w%\"}",
		"POST  |        | a=1&b=2&a=3           | {\"a\":[\"1\",\"3\"],\"b\":\"2\"}",
		"POST  | ?q=1   | a=1&b=2&a=3           | {\"a\":[\"1\",\"3\"],\"b\":\"2\"}",
		"POST  | ?a=q   | a=1&b=2               | {\"a\":\"1\",\"b\":\"2\"}",
		"POST  |        | state=x%20y           | {\"state\":\"x y\"}",
		"POST  | ?q=1   | state=x+y             | {\"state\":\"x y\"}",
		"POST  |        | flag&b=2              | {\"flag\":\"\",\"b\":\"2\"}",
		"POST  | ?q=1   | flag&b=2              | {\"flag\":\"\",\"b\":\"2\"}",
		"POST  |        | a=é                   | {\"a\":\"é\"}",
		"POST  |        | a=1;b=2               | {\"a\":\"1;b=2\"}",
		"PUT   |        | a=x%2By&a=2           | {\"a\":[\"x+y\",\"2\"]}",
		"PATCH |        | a=x%2By&a=2           | {\"a\":[\"x+y\",\"2\"]}",
		"DELETE|        | a=x%2By&a=2           | {\"a\":[\"x+y\",\"2\"]}",
	})
	public void formBodyIsPassedOnAsSent(String method, String query, String body, String formParams) throws Exception {
		JsonObject requestParts = requestReceivedByTest(method, query == null ? "" : query, FORM, body);

		assertThat(OIDFJSON.getString(requestParts.get("body"))).isEqualTo(body);
		assertThat(requestParts.get("body_form_params")).isEqualTo(JsonParser.parseString(formParams));
	}

	@Test
	public void jsonBodyIsPassedOnAsSent() throws Exception {
		String body = "{\"a\": \"x%2By é\"}";
		JsonObject requestParts = requestReceivedByTest("POST", "?q=1", "application/json", body);

		assertThat(OIDFJSON.getString(requestParts.get("body"))).isEqualTo(body);
		assertThat(requestParts.get("body_json")).isEqualTo(JsonParser.parseString(body));
		assertThat(requestParts.has("body_form_params")).isFalse();
	}

	@Test
	public void bodyIsDecodedWithTheDeclaredCharset() throws Exception {
		JsonObject requestParts = requestReceivedByTest("POST", "", "text/plain;charset=ISO-8859-1", "é".getBytes(StandardCharsets.ISO_8859_1));

		assertThat(OIDFJSON.getString(requestParts.get("body"))).isEqualTo("é");
	}

	@Test
	public void multipartBodyIsPassedOnAsSent() throws Exception {
		String body = "--B\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\n1\r\n--B--\r\n";
		JsonObject requestParts = requestReceivedByTest("POST", "", "multipart/form-data; boundary=B", body);

		assertThat(OIDFJSON.getString(requestParts.get("body"))).isEqualTo(body);
	}

	@Test
	public void emptyBodyIsAbsent() throws Exception {
		JsonObject requestParts = requestReceivedByTest("POST", "", FORM, "");

		assertThat(requestParts.has("body")).isFalse();
		assertThat(requestParts.has("body_form_params")).isFalse();
	}

	@Test
	public void queryStringIsDecoded() throws Exception {
		JsonObject requestParts = requestReceivedByTest("GET", "?a=x%2By&a=2&b=x%20y&c=1;d", null, (byte[]) null);

		assertThat(requestParts.get("query_string_params"))
			.isEqualTo(JsonParser.parseString("{\"a\":[\"x+y\",\"2\"],\"b\":\"x y\",\"c\":\"1;d\"}"));
	}

	@ParameterizedTest
	@CsvSource({"POST,a=1&b=%zz", "POST,a=%2", "POST,a=%e0", "POST,=n", "PUT,a=1&b=%zz", "PUT,a=%2", "PUT,a=%e0", "PUT,=n"})
	public void malformedFormBodyIsLoggedAndFailsTheTest(String method, String body) throws Exception {
		assertRequestIsLoggedAndFailsTheTest(
			send(method, "", FORM, body.getBytes(StandardCharsets.UTF_8)), "request body", body);
	}

	@Test
	public void tooManyFormParametersFailTheTest() throws Exception {
		String body = "a=1&".repeat(UrlEncodedFormParser.MAX_PARAMETERS) + "a=1";
		assertRequestIsLoggedAndFailsTheTest(
			send("POST", "", FORM, body.getBytes(StandardCharsets.UTF_8)), "request body", body);
	}

	@ParameterizedTest
	@CsvSource({"GET,q=%zz", "GET,q=%2", "GET,q=%e0", "GET,=n", "POST,q=%zz", "POST,q=%2", "POST,q=%e0", "POST,=n"})
	public void malformedQueryStringIsLoggedAndFailsTheTest(String method, String query) throws Exception {
		assertRequestIsLoggedAndFailsTheTest(send(method, "?" + query, null, null), query, null);
	}

	@Test
	public void tooLargeBodyIsLoggedAndFailsTheTest() throws Exception {
		assertRequestIsLoggedAndFailsTheTest(
			send("POST", "", "application/json", new byte[RawRequestBodyFilter.MAX_BODY_SIZE + 1]), "larger than", null);
	}

	@Test
	public void restOfATooLargeFormIsNotParsed() throws Exception {
		byte[] body = ("a".repeat(RawRequestBodyFilter.MAX_BODY_SIZE + 1) + "%zz").getBytes(StandardCharsets.UTF_8);
		assertRequestIsLoggedAndFailsTheTest(send("PUT", "", FORM, body), "larger than", null);
	}

	@Test
	public void clientThatDoesNotAcceptJsonGetsA400ForAMalformedForm() throws Exception {
		String response = sendTo("/test/" + TEST_ID + "/requesturi", "POST", FORM, "a=%zz".getBytes(StandardCharsets.UTF_8),
			"Accept: application/oauth-authz-req+jwt");

		assertRequestIsLoggedAndFailsTheTest(statusOf(response), "request body", "a=%zz");
	}

	@Test
	public void bodyOfTheMaximumSizeIsPassedOn() throws Exception {
		String body = "x".repeat(RawRequestBodyFilter.MAX_BODY_SIZE);
		assertThat(OIDFJSON.getString(requestReceivedByTest("POST", "", "text/plain", body).get("body"))).isEqualTo(body);
	}

	@Test
	public void mtlsAndWellKnownRequestsArePassedOnAsSent() throws Exception {
		when(test.handleHttpMtls(anyString(), any(), any(), any(), any())).thenReturn(ResponseEntity.ok("handled"));
		when(test.handleWellKnown(anyString(), any(), any(), any(), any())).thenReturn(ResponseEntity.ok("handled"));
		byte[] body = "a=x%2By&a=2".getBytes(StandardCharsets.UTF_8);

		assertThat(statusOf(sendTo("/test-mtls/" + TEST_ID + "/token?q=1", "POST", FORM, body))).isEqualTo(200);
		assertThat(statusOf(sendTo("/.well-known/openid-configuration/test/" + TEST_ID + "?q=1", "POST", FORM, body))).isEqualTo(200);

		ArgumentCaptor<JsonObject> requestParts = ArgumentCaptor.forClass(JsonObject.class);
		verify(test).handleHttpMtls(anyString(), any(), any(), any(), requestParts.capture());
		verify(test).handleWellKnown(anyString(), any(), any(), any(), requestParts.capture());
		assertThat(requestParts.getAllValues()).hasSize(2)
			.allSatisfy(parts -> assertThat(OIDFJSON.getString(parts.get("body"))).isEqualTo("a=x%2By&a=2"));
	}

	@Test
	public void requestWithAPercentEncodedPrefixIsLogged() throws Exception {
		String response = sendTo("/%74est/" + TEST_ID + "/token", "POST", FORM, "a=1".getBytes(StandardCharsets.UTF_8));

		assertRequestIsLoggedAndFailsTheTest(statusOf(response), "Failure to route to path", "a=1");
	}

	@Test
	public void webFingerRequestIsPassedOn() throws Exception {
		String response = sendTo("/.well-known/webfinger?resource=acct%3A" + TEST_ID + ".name@host&rel=x", "GET", null, null);

		assertThat(statusOf(response)).isEqualTo(200);
		verify(test).handleWebfingerRequest(eq("name"), eq("acct"), eq("acct:" + TEST_ID + ".name@host"), any());
	}

	@Test
	public void malformedWebFingerQueryIsLoggedAndFailsTheTest() throws Exception {
		String response = sendTo("/.well-known/webfinger?resource=acct:" + TEST_ID + ".name@host&rel=%zz", "GET", null, null);

		assertRequestIsLoggedAndFailsTheTest(statusOf(response), "rel=%zz", null);
		verify(test, never()).handleWebfingerRequest(anyString(), anyString(), anyString(), any());
	}

	@Test
	public void malformedWebFingerQueryThatNamesNoTestIsReportedToTheClient() throws Exception {
		String response = sendTo("/.well-known/webfinger?rel=%zz", "GET", null, null);

		assertThat(statusOf(response)).isEqualTo(400);
		assertThat(response).contains("is not valid application/x-www-form-urlencoded data");
	}

	@Test
	public void webFingerRequestWithoutAResourceIsRejected() throws Exception {
		String response = sendTo("/.well-known/webfinger?rel=x", "GET", null, null);

		assertThat(statusOf(response)).isEqualTo(400);
		assertThat(response).contains("resource parameter missing");
	}

	private void assertRequestIsLoggedAndFailsTheTest(int status, String expectedInMessage, String loggedBody) throws Exception {
		assertThat(status).isEqualTo(400);

		ArgumentCaptor<Map<String, Object>> logged = ArgumentCaptor.captor();
		ArgumentCaptor<TestInterruptedException> failure = ArgumentCaptor.forClass(TestInterruptedException.class);
		InOrder order = inOrder(eventLog, test);
		order.verify(eventLog).log(anyString(), anyString(), anyMap(), logged.capture());
		order.verify(test).handleException(failure.capture(), anyString());
		verify(test, never()).handleHttp(anyString(), any(), any(), any(), any());

		assertThat(failure.getValue()).hasMessageContaining(expectedInMessage);
		assertThat(logged.getValue().get("http")).isEqualTo("incoming");
		if (loggedBody != null) {
			assertThat(OIDFJSON.getString((JsonElement) logged.getValue().get("incoming_body"))).isEqualTo(loggedBody);
		}
	}
}
