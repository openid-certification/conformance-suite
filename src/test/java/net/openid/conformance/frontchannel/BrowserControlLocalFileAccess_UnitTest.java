package net.openid.conformance.frontchannel;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.openid.conformance.logging.EventLog;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.runner.TestExecutionManager;
import net.openid.conformance.testmodule.OIDFJSON;
import net.openid.conformance.testmodule.TestFailureException;
import org.htmlunit.FormEncodingType;
import org.htmlunit.HttpMethod;
import org.htmlunit.MockWebConnection;
import org.htmlunit.WebClient;
import org.htmlunit.WebRequest;
import org.htmlunit.util.KeyDataPair;
import org.htmlunit.util.NameValuePair;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The scripted browser visits URLs taken from the test configuration and from pages served by the
 * system under test. Neither may make it read a file from the machine the suite runs on, because
 * what the browser loads is written to the test log.
 */
public class BrowserControlLocalFileAccess_UnitTest {

	private static final String FILE_CONTENT = "local-file-content-b7e1c4";
	private static final String HTTP_CONTENT = "http-content-3fa80c";

	@TempDir
	Path tempDir;

	private final List<Map<String, Object>> eventLogEntries = new CopyOnWriteArrayList<>();
	private final List<String> requestedPaths = new CopyOnWriteArrayList<>();
	private final ExecutorService executor = Executors.newSingleThreadExecutor();
	private HttpServer server;
	private BrowserControl browser;
	private Callable<?> webRunner;
	private final List<JsonObject> runnerSnapshots = new CopyOnWriteArrayList<>();
	private String fileUrl;
	private String javaScriptFileUrl;

	@BeforeEach
	public void setUp() throws Exception {
		Path file = tempDir.resolve("local.html");
		Files.writeString(file, "<html><body>" + FILE_CONTENT + "</body></html>");
		fileUrl = file.toUri().toString();

		Path javaScriptFile = tempDir.resolve("local.js");
		Files.writeString(javaScriptFile, javaScriptShowing(FILE_CONTENT));
		javaScriptFileUrl = javaScriptFile.toUri().toString();

		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/script-navigation", exchange -> {
			byte[] body = ("<html><head><script>window.location.href = '" + fileUrl + "';</script></head>"
				+ "<body>navigating</body></html>").getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.createContext("/http-redirect", exchange -> {
			exchange.getResponseHeaders().add("Location", fileUrl);
			exchange.sendResponseHeaders(302, -1);
			exchange.close();
		});
		server.createContext("/web-redirect", exchange -> {
			exchange.getResponseHeaders().add("Location", "/http.html");
			exchange.sendResponseHeaders(302, -1);
			exchange.close();
		});
		server.createContext("/started", exchange -> respond(exchange, "text/plain", ""));
		server.createContext("/http.html", exchange -> respond(exchange, "text/html", "<html><body>" + HTTP_CONTENT + "</body></html>"));
		server.createContext("/http.js", exchange -> respond(exchange, "text/javascript", javaScriptShowing(HTTP_CONTENT)));
		for (LocalFileLoadMechanism mechanism : LocalFileLoadMechanism.values()) {
			server.createContext("/local-file/" + mechanism, exchange -> respond(exchange, "text/html",
				mechanism.pageLoading(mechanism.loadsJavaScript() ? javaScriptFileUrl : fileUrl, "/started")));
			server.createContext("/http-resource/" + mechanism, exchange -> respond(exchange, "text/html",
				mechanism.pageLoading(mechanism.loadsJavaScript() ? "/http.js" : "/http.html", "/started")));
		}
		server.start();
	}

	private static String javaScriptShowing(String content) {
		return "document.body.setAttribute('data-loaded', '" + content + "');";
	}

	private void respond(HttpExchange exchange, String contentType, String content) throws IOException {
		requestedPaths.add(exchange.getRequestURI().getPath());
		byte[] body = content.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", contentType + "; charset=utf-8");
		exchange.sendResponseHeaders(200, body.length);
		exchange.getResponseBody().write(body);
		exchange.close();
	}

	@AfterEach
	public void tearDown() {
		executor.shutdownNow();
		server.stop(0);
	}

	@ParameterizedTest
	@ValueSource(strings = {"%s", "FILE:%s", " %s", "url:%s"})
	public void fileUrlIsRejectedBeforeTheBrowserStarts(String format) {
		String url = format.contains("FILE:") ? "FILE:" + fileUrl.substring("file:".length()) : format.formatted(fileUrl);
		configureBrowser("*");

		assertThatThrownBy(() -> browser.goToUrl(url))
			.isInstanceOf(TestFailureException.class)
			.hasMessageContaining("http or https");

		assertThat(webRunner).isNull();
		assertThat(browser.runnersActive()).isFalse();
		assertThat(eventLogEntries).extracting(String::valueOf).noneMatch(e -> e.contains(FILE_CONTENT));
	}

	@Test
	public void unmatchedNonHttpUrlIsStillOfferedToTheUser() {
		configureBrowser("http://127.0.0.1*");

		browser.goToUrl("openid4vp://authorize?client_id=x");

		assertThat(webRunner).isNull();
		assertThat(browser.getUrls()).containsExactly("openid4vp://authorize?client_id=x");
	}

	@ParameterizedTest
	@ValueSource(strings = {
		"<input type='file' id='entry'>",
		"<input type='checkbox' id='entry'>",
		"<input type='hidden' id='entry'>",
		"<input type='month' id='entry'>",
		"<input type='week' id='entry'>",
		"<input type='datetime-local' id='entry'>",
		"<input type='range' id='entry'>",
		"<input type='color' id='entry'>",
		"<select id='entry'><option>One</option></select>",
		"<div id='entry' contenteditable='true'>old</div>",
		"<button id='entry'>Submit</button>"
	})
	public void textCommandRejectsNonTextFields(String field) {
		server.createContext("/field", exchange -> respond(exchange, "text/html", "<html><body>" + field + "</body></html>"));
		configureBrowser("http://127.0.0.1*", """
			[["text", "id", "entry", "example"]]
			""");

		Future<?> result = startVisit("/field");

		assertThatThrownBy(() -> result.get(60, TimeUnit.SECONDS))
			.isInstanceOf(ExecutionException.class)
			.cause().isInstanceOf(TestFailureException.class)
			.hasMessageContaining("'text' command").hasMessageContaining("not a text field");
	}

	@ParameterizedTest
	@CsvSource({
		"<input name='entry' value='old'>, 12345",
		"<input type='password' name='entry' value='old'>, 12345",
		"<input type='email' name='entry' value='old@example.com'>, user@example.com",
		"<input type='number' name='entry' value='42'>, 12345",
		"<textarea name='entry'>old</textarea>, 12345"
	})
	public void textCommandReplacesFieldValue(String field, String value) throws Exception {
		server.createContext("/form", exchange -> respond(exchange, "text/html", """
			<html><body><form action="/http.html">
			%s
			<button id="submit" type="submit">Submit</button>
			</form></body></html>
			""".formatted(field)));
		configureBrowser("http://127.0.0.1*", """
			[["text", "name", "entry", "%s"], ["click", "id", "submit"]]
			""".formatted(value));

		startVisit("/form").get(60, TimeUnit.SECONDS);

		assertThat(eventLogEntries).filteredOn(e -> "complete".equals(e.get("browser")))
			.extracting(e -> e.get("url"))
			.containsExactly(pageUrl("/http.html?entry=" + URLEncoder.encode(value, StandardCharsets.UTF_8)));
	}

	@Test
	public void fileBackedUploadIsRejectedBeforeTransport() throws Exception {
		configureBrowser("http://127.0.0.1*", "[]");
		browser.goToUrl(pageUrl("/upload"));
		SeleniumBrowserRunner.ResponseCodeHtmlUnitDriver driver = ((SeleniumBrowserRunner) webRunner).new ResponseCodeHtmlUnitDriver();
		try {
			WebClient client = driver.getWebClient();
			MockWebConnection connection = new MockWebConnection();
			connection.setDefaultResponse("ok");
			client.setWebConnection(connection);

			WebRequest request = new WebRequest(URI.create(pageUrl("/upload")).toURL(), HttpMethod.POST);
			request.setEncodingType(FormEncodingType.MULTIPART);
			NameValuePair field = new NameValuePair("description", "test");
			KeyDataPair file = new KeyDataPair("upload", tempDir.resolve("local.html").toFile(),
				"local.html", "text/html", StandardCharsets.UTF_8);
			request.setRequestParameters(List.of(field, file));

			assertThatThrownBy(() -> client.loadWebResponse(request))
				.isInstanceOf(IOException.class)
				.hasMessageContaining("scripted browser does not support this request");
			assertThat(connection.getRequestCount()).isZero();

			KeyDataPair inMemory = new KeyDataPair("upload", null, "note.txt", "text/plain", StandardCharsets.UTF_8);
			inMemory.setData("note".getBytes(StandardCharsets.UTF_8));
			request.setRequestParameters(List.of(field, inMemory));
			client.loadWebResponse(request);
			assertThat(connection.getRequestCount()).isOne();
		} finally {
			driver.quit();
		}
	}

	@Test
	public void redirectToLocalFileIsRejectedForItsScheme() {
		configureBrowser("http://127.0.0.1*");

		Future<?> result = startVisit("/http-redirect");

		assertThatThrownBy(() -> result.get(60, TimeUnit.SECONDS))
			.isInstanceOf(ExecutionException.class)
			.cause().isInstanceOf(TestFailureException.class)
			.rootCause().isInstanceOf(IOException.class)
			.hasMessageContaining("Redirect to the non HTTP(S) url 'file:");
		assertNothingReadFromLocalFile();
	}

	@Test
	public void redirectToHttpPageIsFollowed() throws Exception {
		configureBrowser("http://127.0.0.1*", "[]");

		startVisit("/web-redirect").get(60, TimeUnit.SECONDS);

		assertThat(requestedPaths).contains("/http.html");
		assertThat(runnerSnapshots).singleElement().satisfies(snapshot ->
			assertThat(OIDFJSON.getString(snapshot.get("lastResponseContent"))).contains(HTTP_CONTENT));
		assertThat(eventLogEntries).extracting(String::valueOf).anyMatch(e -> e.contains(HTTP_CONTENT));
	}

	@Test
	public void scriptCannotNavigateToLocalFile() {
		configureBrowser("http://127.0.0.1*");

		visit("/script-navigation");
		assertNothingReadFromLocalFile();
	}

	@ParameterizedTest
	@EnumSource(value = LocalFileLoadMechanism.class, mode = EnumSource.Mode.EXCLUDE, names = {"IFRAME", "WINDOW_OPEN"})
	public void pageCannotLoadALocalFile(LocalFileLoadMechanism mechanism) {
		configureBrowser("http://127.0.0.1*");

		visit("/local-file/" + mechanism);

		assertThat(requestedPaths).contains("/started");
		assertNothingReadFromLocalFile();
	}

	/**
	 * Shows that what a page loads in each of these ways does reach the test log, so its absence
	 * above means the file was not loaded. The content of a frame or of a window the page opens is
	 * not logged, so the log cannot show whether those loaded; HtmlUnitLocalFileAccess_UnitTest
	 * covers them.
	 */
	@ParameterizedTest
	@EnumSource(value = LocalFileLoadMechanism.class, mode = EnumSource.Mode.EXCLUDE, names = {"IFRAME", "WINDOW_OPEN"})
	public void whatAPageLoadsOverHttpIsLogged(LocalFileLoadMechanism mechanism) {
		configureBrowser("http://127.0.0.1*");

		visit("/http-resource/" + mechanism);

		assertThat(requestedPaths).contains("/started");
		assertThat(eventLogEntries).extracting(String::valueOf).anyMatch(e -> e.contains(HTTP_CONTENT));
	}

	private String pageUrl(String path) {
		return "http://127.0.0.1:" + server.getAddress().getPort() + path;
	}

	private Future<?> startVisit(String path) {
		browser.goToUrl(pageUrl(path));
		// Start after goToUrl has registered the runner so the log callbacks can observe it.
		return executor.submit(webRunner);
	}

	private void visit(String path) {
		Future<?> result = startVisit(path);
		// The deliberate wait timeout records the final page and DOM in the event log.
		assertThatThrownBy(() -> result.get(60, TimeUnit.SECONDS))
			.isInstanceOf(ExecutionException.class)
			.cause().isInstanceOf(TestFailureException.class)
			.hasMessageContaining("Timed out waiting:");
	}

	private void assertNothingReadFromLocalFile() {
		assertThat(eventLogEntries).extracting(String::valueOf).noneMatch(e -> e.contains(FILE_CONTENT));
		assertThat(runnerSnapshots).isNotEmpty().extracting(String::valueOf).noneMatch(e -> e.contains(FILE_CONTENT));
	}

	private void configureBrowser(String match) {
		configureBrowser(match, """
			[["wait", "contains", "never-part-of-a-url", 2]]
			""");
	}

	private void configureBrowser(String match, String commands) {
		JsonObject config = JsonParser.parseString("""
			{
				"browser": [
					{
						"match": "%s",
						"tasks": [
							{
								"task": "Wait",
								"match": "*",
								"commands": %s
							}
						]
					}
				]
			}
			""".formatted(match, commands)).getAsJsonObject();

		TestExecutionManager executionManager = new TestExecutionManager("test-id", null, null, null) {
			@Override
			public synchronized void runInBackground(Callable<?> callable) {
				webRunner = callable;
			}
		};

		EventLog eventLog = new EventLog() {
			@Override
			public void log(String testId, String source, Map<String, String> owner, String msg) {
				eventLogEntries.add(Map.of("msg", msg));
			}

			@Override
			public void log(String testId, String source, Map<String, String> owner, JsonObject obj) {
				eventLogEntries.add(Map.of("msg", String.valueOf(obj)));
			}

			@Override
			public void log(String testId, String source, Map<String, String> owner, Map<String, Object> map) {
				eventLogEntries.add(map);
				// WebRunner removes itself in finally, before the future completes.
				if ("response".equals(map.get("http")) || map.containsKey("current_dom")) {
					runnerSnapshots.addAll(browser.getWebRunners());
				}
			}

			@Override
			public void createIndexes() {
			}
		};

		browser = new BrowserControl(config, "test-id", new TestInstanceEventLog("test-id", Map.of(), eventLog), executionManager, null, new BrowserSettings(name -> null));
	}
}
