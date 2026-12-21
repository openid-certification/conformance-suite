package net.openid.conformance.frontchannel;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import net.openid.conformance.logging.EventLog;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.runner.TestExecutionManager;
import net.openid.conformance.testmodule.TestFailureException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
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

	@TempDir
	Path tempDir;

	private final List<Map<String, Object>> eventLogEntries = new CopyOnWriteArrayList<>();
	private final ExecutorService executor = Executors.newSingleThreadExecutor();
	private HttpServer server;
	private Future<?> webRunner;
	private String fileUrl;

	@BeforeEach
	public void setUp() throws Exception {
		Path file = tempDir.resolve("local.html");
		Files.writeString(file, "<html><body>" + FILE_CONTENT + "</body></html>");
		fileUrl = file.toUri().toString();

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
		server.start();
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
		BrowserControl browser = browserMatching("*");

		assertThatThrownBy(() -> browser.goToUrl(url))
			.isInstanceOf(TestFailureException.class)
			.hasMessageContaining("http or https");

		assertThat(webRunner).isNull();
		assertThat(browser.runnersActive()).isFalse();
		assertNothingReadFromLocalFile(browser);
	}

	@Test
	public void unmatchedNonHttpUrlIsStillOfferedToTheUser() {
		BrowserControl browser = browserMatching("http://127.0.0.1*");

		browser.goToUrl("openid4vp://authorize?client_id=x");

		assertThat(webRunner).isNull();
		assertThat(browser.getUrls()).containsExactly("openid4vp://authorize?client_id=x");
	}

	@ParameterizedTest
	@ValueSource(strings = {"/script-navigation", "/http-redirect"})
	public void pageCannotSendTheBrowserToALocalFile(String path) throws Exception {
		BrowserControl browser = browserMatching("http://127.0.0.1*");

		browser.goToUrl("http://127.0.0.1:" + server.getAddress().getPort() + path);
		try {
			webRunner.get(60, TimeUnit.SECONDS);
		} catch (java.util.concurrent.ExecutionException e) {
			// the WebRunner reports a failed visit or a timed out 'wait' as a TestFailureException
			assertThat(e.getCause()).isInstanceOf(TestFailureException.class);
		}

		assertNothingReadFromLocalFile(browser);
	}

	private void assertNothingReadFromLocalFile(BrowserControl browser) {
		assertThat(eventLogEntries).extracting(String::valueOf).noneMatch(e -> e.contains(FILE_CONTENT));
		assertThat(browser.getWebRunners()).extracting(String::valueOf).noneMatch(e -> e.contains(FILE_CONTENT));
	}

	private BrowserControl browserMatching(String match) {
		JsonObject config = JsonParser.parseString("""
			{
				"browser": [
					{
						"match": "%s",
						"tasks": [
							{
								"task": "Wait",
								"match": "*",
								"commands": [["wait", "contains", "never-part-of-a-url", 2]]
							}
						]
					}
				]
			}
			""".formatted(match)).getAsJsonObject();

		TestExecutionManager executionManager = new TestExecutionManager("test-id", null, null, null) {
			@Override
			public synchronized void runInBackground(Callable<?> callable) {
				webRunner = executor.submit(callable);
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
			}

			@Override
			public void createIndexes() {
			}
		};

		return new BrowserControl(config, "test-id", new TestInstanceEventLog("test-id", Map.of(), eventLog), executionManager, null);
	}
}
