package net.openid.conformance.info;

import com.google.common.collect.ImmutableMap;
import net.openid.conformance.info.RunBudgetService.Overrun;
import net.openid.conformance.info.RunBudgetService.Usage;
import org.bson.Document;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class RunBudgetService_UnitTest {

	private static final Instant NOW = Instant.parse("2026-10-08T12:00:00Z");
	private static final Instant HOUR_AGO = NOW.minus(Duration.ofHours(1));
	private static final Instant WEEK_AGO = NOW.minus(Duration.ofDays(7));
	private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
	private static final Map<String, String> OWNER = ImmutableMap.of("sub", "1234", "iss", "https://accounts.example.com");

	/** Answers each window with a fixed count and remembers what it was asked. */
	private static final class FakeHistory implements RunBudgetService.RunHistory {
		private final long lastHour;
		private final long lastWeek;
		private final List<Instant> counted = new ArrayList<>();
		private final List<Long> skipped = new ArrayList<>();
		private final List<Document> overrides = new ArrayList<>();
		private Instant startedOfRun;
		private Instant startedOfRunInWeek;
		private boolean broken;

		FakeHistory(long lastHour, long lastWeek) {
			this.lastHour = lastHour;
			this.lastWeek = lastWeek;
		}

		@Override
		public long countSince(Map<String, String> owner, Instant since) {
			if (broken) {
				throw new IllegalStateException("database is down");
			}
			assertThat(owner).isEqualTo(OWNER);
			counted.add(since);
			return since.equals(HOUR_AGO) ? lastHour : lastWeek;
		}

		@Override
		public Optional<Instant> startedOfRunSince(Map<String, String> owner, Instant since, long skip) {
			skipped.add(skip);
			return Optional.ofNullable(since.equals(WEEK_AGO) && startedOfRunInWeek != null ? startedOfRunInWeek : startedOfRun);
		}

		@Override
		public List<Document> overrides(Map<String, String> owner) {
			return overrides;
		}

		@Override
		public void ensureIndexInBackground(Runnable whenReady) {
			throw new UnsupportedOperationException("the tests mark the index ready themselves");
		}
	}

	private static RunBudgetService service(long perHour, long perWeek, FakeHistory history) {
		RunBudgetService service = new RunBudgetService(perHour, perWeek, "5.3.7", history, CLOCK);
		service.markIndexReady();
		return service;
	}

	@Test
	void aRunWithinBothLimitsIsAllowed() {
		FakeHistory history = new FakeHistory(499, 4999);

		assertThat(service(500, 5000, history).check(OWNER, false)).isEmpty();
		assertThat(history.counted).containsExactly(HOUR_AGO, WEEK_AGO);
	}

	@Test
	void theRunThatWouldExceedTheHourlyLimitIsRefusedUntilEnoughRunsLeaveTheWindow() {
		FakeHistory history = new FakeHistory(502, 600);
		history.startedOfRun = NOW.minus(Duration.ofMinutes(45));

		Optional<Overrun> overrun = service(500, 5000, history).check(OWNER, false);

		assertThat(overrun).contains(new Overrun(Duration.ofHours(1), 500, 502, Duration.ofMinutes(15)));
		// 502 runs against a limit of 500: the owner is under it again when the third oldest has gone
		assertThat(history.skipped).containsExactly(2L);
	}

	@Test
	void theRunThatWouldExceedTheWeeklyLimitIsRefused() {
		FakeHistory history = new FakeHistory(3, 5000);
		history.startedOfRun = NOW.minus(Duration.ofDays(6));

		Optional<Overrun> overrun = service(500, 5000, history).check(OWNER, false);

		assertThat(overrun).contains(new Overrun(Duration.ofDays(7), 5000, 5000, Duration.ofDays(1)));
	}

	@Test
	void anOwnerOverBothLimitsWaitsForTheLaterOfTheTwo() {
		FakeHistory history = new FakeHistory(500, 5000);
		history.startedOfRun = NOW.minus(Duration.ofMinutes(55));
		history.startedOfRunInWeek = NOW.minus(Duration.ofDays(1));

		assertThat(service(500, 5000, history).check(OWNER, false))
			.contains(new Overrun(Duration.ofDays(7), 5000, 5000, Duration.ofDays(6)));

		// the week frees a run in a minute, the hour not for another five
		history.startedOfRunInWeek = WEEK_AGO.plus(Duration.ofMinutes(1));
		assertThat(service(500, 5000, history).check(OWNER, false))
			.contains(new Overrun(Duration.ofHours(1), 500, 500, Duration.ofMinutes(5)));
	}

	@Test
	void retryAfterIsRoundedUpToAWholeSecond() {
		FakeHistory history = new FakeHistory(500, 600);
		history.startedOfRun = HOUR_AGO.plus(Duration.ofMillis(4200));

		assertThat(service(500, 5000, history).check(OWNER, false).map(Overrun::retryAfter)).contains(Duration.ofSeconds(5));

		history.startedOfRun = HOUR_AGO.plus(Duration.ofSeconds(5)).plusNanos(1000);
		assertThat(service(500, 5000, history).check(OWNER, false).map(Overrun::retryAfter)).contains(Duration.ofSeconds(6));
	}

	@Test
	void retryAfterIsAtLeastASecond() {
		FakeHistory history = new FakeHistory(500, 600);

		assertThat(service(500, 5000, history).check(OWNER, false))
			.contains(new Overrun(Duration.ofHours(1), 500, 500, Duration.ofSeconds(1)));

		history.startedOfRun = HOUR_AGO;
		assertThat(service(500, 5000, history).check(OWNER, false))
			.contains(new Overrun(Duration.ofHours(1), 500, 500, Duration.ofSeconds(1)));
	}

	@Test
	void aLimitOfZeroSwitchesThatWindowOff() {
		FakeHistory history = new FakeHistory(100_000, 100_000);

		assertThat(service(0, 0, history).check(OWNER, false)).isEmpty();
		assertThat(history.counted).isEmpty();

		FakeHistory weeklyOnly = new FakeHistory(100_000, 10);
		assertThat(service(0, 5000, weeklyOnly).check(OWNER, false)).isEmpty();
		assertThat(weeklyOnly.counted).containsExactly(WEEK_AGO);
	}

	@Test
	void adminsAreExempt() {
		FakeHistory history = new FakeHistory(100_000, 100_000);

		assertThat(service(500, 5000, history).check(OWNER, true)).isEmpty();
		assertThat(history.counted).isEmpty();
	}

	@Test
	void noBudgetIsAppliedUntilTheIndexIsReady() {
		FakeHistory history = new FakeHistory(100_000, 100_000);
		RunBudgetService service = new RunBudgetService(500, 5000, "5.3.7", history, CLOCK);

		assertThat(service.check(OWNER, false)).isEmpty();
		assertThat(history.counted).isEmpty();
	}

	@Test
	void aRequestWithNoOwnerIsAllowed() {
		FakeHistory history = new FakeHistory(100_000, 100_000);

		assertThat(service(500, 5000, history).check(null, false)).isEmpty();
		assertThat(history.counted).isEmpty();
	}

	@Test
	void aRunIsAllowedWhenTheDatabaseCannotBeRead() {
		FakeHistory history = new FakeHistory(100_000, 100_000);
		history.broken = true;

		assertThat(service(500, 5000, history).check(OWNER, false)).isEmpty();
	}

	@Test
	void anOverrideReplacesTheLimitsItNamesUntilItExpires() {
		FakeHistory history = new FakeHistory(1500, 6000);
		history.overrides.add(new Document("perHour", 2000).append("expires", "2026-10-08T12:00:01Z"));

		// perWeek is not in the override, so the server's 5000 still applies
		assertThat(service(500, 5000, history).check(OWNER, false).map(Overrun::window)).contains(Duration.ofDays(7));

		history.overrides.set(0, new Document("perHour", 2000).append("perWeek", 0).append("expires", "2026-10-08T12:00:01Z"));
		assertThat(service(500, 5000, history).check(OWNER, false)).isEmpty();

		history.overrides.set(0, new Document("perHour", 2000).append("perWeek", 0).append("expires", "2026-10-08T12:00:00Z"));
		assertThat(service(500, 5000, history).check(OWNER, false).map(Overrun::limit)).contains(500L);
	}

	@Test
	void anOverrideCanLowerALimit() {
		FakeHistory history = new FakeHistory(1, 1);
		history.overrides.add(new Document("perHour", 1).append("expires", "2027-01-01T00:00:00Z"));

		assertThat(service(500, 5000, history).check(OWNER, false).map(Overrun::limit)).contains(1L);
	}

	@Test
	void anOverrideLimitThatIsNotAWholeNumberOfZeroOrMoreIsTheServers() {
		FakeHistory history = new FakeHistory(1500, 1500);
		history.overrides.add(new Document("expires", "2027-01-01T00:00:00Z"));

		for (Object invalid : new Object[] {-1, 0.9, -0.5, 2000.5, "2000", Double.NaN, Double.POSITIVE_INFINITY}) {
			history.overrides.set(0, new Document("perHour", invalid).append("perWeek", invalid).append("expires", "2027-01-01T00:00:00Z"));
			assertThat(service(500, 5000, history).check(OWNER, false).map(Overrun::limit)).as("a limit of %s", invalid).contains(500L);
		}

		// mongosh stores a number typed by hand as a double
		history.overrides.set(0, new Document("perHour", 2000.0).append("perWeek", 0.0).append("expires", "2027-01-01T00:00:00Z"));
		assertThat(service(500, 5000, history).check(OWNER, false)).isEmpty();
	}

	@Test
	void anOverrideWithoutAValidExpiryIsIgnored() {
		FakeHistory history = new FakeHistory(1500, 1500);
		history.overrides.add(new Document("perHour", 2000));
		history.overrides.add(new Document("perHour", 2000).append("expires", "next year"));
		history.overrides.add(new Document("perHour", 2000).append("expires", 20270101));

		assertThat(service(500, 5000, history).check(OWNER, false).map(Overrun::limit)).contains(500L);
	}

	@Test
	void theMessageRoundsTheWaitUp() {
		RunBudgetService service = service(500, 5000, new FakeHistory(0, 0));

		assertThat(service.describe(new Overrun(Duration.ofHours(1), 500, 500, Duration.ofSeconds(119)))).contains("more in 119 seconds. ");
		assertThat(service.describe(new Overrun(Duration.ofHours(1), 500, 500, Duration.ofSeconds(121)))).contains("more in 3 minutes. ");
		assertThat(service.describe(new Overrun(Duration.ofDays(7), 5000, 5000, Duration.ofMinutes(121)))).contains("more in 3 hours. ");
		assertThat(service.describe(new Overrun(Duration.ofDays(7), 5000, 5000, Duration.ofHours(3)))).contains("more in 3 hours. ");
		assertThat(service.describe(new Overrun(Duration.ofDays(7), 5000, 5000, Duration.ofHours(3).plusSeconds(1)))).contains("more in 4 hours. ");
	}

	@Test
	void usageCountsEachWindowThatHasALimit() {
		FakeHistory history = new FakeHistory(12, 312);

		assertThat(service(500, 5000, history).usage(OWNER, false)).containsExactly(
			new Usage(Duration.ofHours(1), 500, 12, null), new Usage(Duration.ofDays(7), 5000, 312, null));
		assertThat(service(0, 5000, history).usage(OWNER, false)).containsExactly(new Usage(Duration.ofDays(7), 5000, 312, null));

		history.overrides.add(new Document("perHour", 0).append("perWeek", 0).append("expires", "2027-01-01T00:00:00Z"));
		assertThat(service(500, 5000, history).usage(OWNER, false)).isEmpty();
	}

	@Test
	void usageSaysHowLongToWaitOnceALimitIsReached() {
		FakeHistory history = new FakeHistory(500, 600);
		history.startedOfRun = NOW.minus(Duration.ofMinutes(13));

		assertThat(service(500, 5000, history).usage(OWNER, false)).containsExactly(
			new Usage(Duration.ofHours(1), 500, 500, Duration.ofMinutes(47)), new Usage(Duration.ofDays(7), 5000, 600, null));
	}

	@Test
	void usageIsEmptyWhenNoBudgetApplies() {
		FakeHistory history = new FakeHistory(12, 312);

		assertThat(service(0, 0, history).usage(OWNER, false)).isEmpty();
		assertThat(service(500, 5000, history).usage(OWNER, true)).isEmpty();
		assertThat(service(500, 5000, history).usage(null, false)).isEmpty();
		assertThat(new RunBudgetService(500, 5000, "5.3.7", history, CLOCK).usage(OWNER, false)).isEmpty();
		assertThat(history.counted).isEmpty();

		history.broken = true;
		assertThat(service(500, 5000, history).usage(OWNER, false)).isEmpty();
	}

	@Test
	void theMessageSaysWhenToRetryAndWhereToFindTheMatchingDockerImage() {
		RunBudgetService service = service(500, 5000, new FakeHistory(0, 0));

		assertThat(service.describe(new Overrun(Duration.ofHours(1), 500, 502, Duration.ofMinutes(15))))
			.startsWith("You have created 502 test modules in the last hour and this server allows 500. "
				+ "You can create more in 15 minutes. ")
			.contains("image tag release-v5.3.7 is the release this server is based on")
			.endsWith("https://gitlab.com/openid/conformance-suite/-/wikis/Developers/Build-&-Run");
		assertThat(service.describe(new Overrun(Duration.ofDays(7), 5000, 5000, Duration.ofHours(30))))
			.startsWith("You have created 5000 test modules in the last 7 days and this server allows 5000. "
				+ "You can create more in 30 hours. ");
		assertThat(service.describe(new Overrun(Duration.ofHours(1), 500, 500, Duration.ofSeconds(90))))
			.contains("You can create more in 90 seconds. ");
	}
}
