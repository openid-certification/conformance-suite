package net.openid.conformance.frontchannel;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import net.openid.conformance.logging.EventLog;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.runner.TestExecutionManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Stopping a test cancels its scripted browser, usually while the browser is polling in a 'wait'
 * command. That is the suite's own doing, so it must not be reported as an error: an ERROR on the
 * server log raises an alert in the deployment's error monitoring.
 */
public class BrowserControlCancellation_UnitTest {

	private static final String PAGE = """
		<html>
		<head><script>setInterval(function () {}, 50);</script></head>
		<body><p id="present">Waiting for something that never arrives</p></body>
		</html>
		""";

	private final Logger rootLogger = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
	private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
	private final List<Map<String, Object>> eventLogEntries = new CopyOnWriteArrayList<>();
	private final ExecutorService executor = Executors.newSingleThreadExecutor();
	private HttpServer server;
	private Future<?> webRunner;

	@BeforeEach
	public void setUp() throws Exception {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			byte[] body = PAGE.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
		appender.list = new CopyOnWriteArrayList<>();
		appender.start();
		rootLogger.addAppender(appender);
	}

	@AfterEach
	public void tearDown() {
		rootLogger.detachAppender(appender);
		executor.shutdownNow();
		server.stop(0);
	}

	@Test
	public void cancellingDuringWaitCommandIsNotReportedAsAnError() throws Exception {
		BrowserControl browser = browserWithCommands("""
			[["wait", "id", "never-present", 30]]
			""");

		browser.goToUrl(pageUrl());
		waitFor(() -> eventLogEntries.stream().anyMatch(e -> "Waiting".equals(e.get("msg"))));

		webRunner.cancel(true);
		awaitWebRunnerThreadIdle();

		assertThat(appender.list)
			.filteredOn(e -> e.getLevel().isGreaterOrEqual(Level.WARN))
			.extracting(ILoggingEvent::getFormattedMessage)
			.isEmpty();
		assertThat(eventLogEntries)
			.extracting(e -> String.valueOf(e.get("result")))
			.doesNotContain("FAILURE");
	}

	@Test
	public void cancellingDuringDelayBeforeVisitIsNotReportedAsAnError() throws Exception {
		BrowserControl browser = browserWithCommands("[]");

		browser.goToUrl(pageUrl(), null, "GET", 30);
		waitFor(() -> appender.list.stream().anyMatch(e -> e.getFormattedMessage().contains("Sending BrowserControl to")));

		webRunner.cancel(true);
		awaitWebRunnerThreadIdle();

		assertThat(appender.list)
			.filteredOn(e -> e.getLevel().isGreaterOrEqual(Level.WARN))
			.extracting(ILoggingEvent::getFormattedMessage)
			.isEmpty();
		assertThat(eventLogEntries)
			.extracting(e -> String.valueOf(e.get("result")))
			.doesNotContain("FAILURE");
	}

	@Test
	public void timeoutOfWaitCommandIsStillReportedAsAFailure() throws Exception {
		BrowserControl browser = browserWithCommands("""
			[["wait", "id", "never-present", 1]]
			""");

		browser.goToUrl(pageUrl());
		awaitWebRunnerThreadIdle();

		assertThat(appender.list)
			.filteredOn(e -> e.getLevel() == Level.ERROR)
			.extracting(ILoggingEvent::getFormattedMessage)
			.containsExactly("test-id: WebRunner caught exception");
		assertThat(eventLogEntries)
			.extracting(e -> String.valueOf(e.get("result")))
			.contains("FAILURE");
	}

	private String pageUrl() {
		return "http://127.0.0.1:" + server.getAddress().getPort() + "/login";
	}

	private BrowserControl browserWithCommands(String commands) {
		JsonObject config = JsonParser.parseString("""
			{
				"browser": [
					{
						"match": "http://127.0.0.1*",
						"tasks": [
							{
								"task": "Wait",
								"match": "http://127.0.0.1*",
								"commands": %s
							}
						]
					}
				]
			}
			""".formatted(commands)).getAsJsonObject();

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
				eventLogEntries.add(Map.of("msg", String.valueOf(obj.get("msg"))));
			}

			@Override
			public void log(String testId, String source, Map<String, String> owner, Map<String, Object> map) {
				eventLogEntries.add(map);
			}

			@Override
			public void createIndexes() {
			}
		};

		return new BrowserControl(config, "test-id", new TestInstanceEventLog("test-id", Map.of(), eventLog), executionManager, null, new BrowserSettings(name -> null));
	}

	/**
	 * The single worker thread only takes this no-op once the WebRunner has returned, which is after
	 * it has closed its browser.
	 */
	private void awaitWebRunnerThreadIdle() throws Exception {
		executor.submit(() -> { }).get(60, TimeUnit.SECONDS);
	}

	private static void waitFor(BooleanSupplier condition) throws InterruptedException {
		Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
		while (!condition.getAsBoolean()) {
			assertThat(Instant.now()).as("condition met within 30 seconds").isBefore(deadline);
			TimeUnit.MILLISECONDS.sleep(20);
		}
	}
}
