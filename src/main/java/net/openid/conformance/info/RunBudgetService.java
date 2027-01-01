package net.openid.conformance.info;

import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Projections;
import com.mongodb.client.model.Sorts;
import jakarta.annotation.PostConstruct;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The per-owner budget of test module runs: how many an owner may create in the last hour
 * and in the last seven days.
 *
 * <p>Both limits default to 0, which switches the budget off, so a self-hosted deployment is
 * not affected unless it sets {@code fintechlabs.run_budget.per_hour} or
 * {@code fintechlabs.run_budget.per_week}. Admins have no budget.
 *
 * <p>An owner can be given limits of its own, until a date, with a document in the
 * {@value #OVERRIDE_COLLECTION} collection:
 * <pre>{owner: {sub: "...", iss: "..."}, perHour: 2000, perWeek: 20000, expires: "2027-03-01T00:00:00Z"}</pre>
 * A limit that is left out, or is not a whole number that is 0 or more, is the server's,
 * and a limit of 0 is no limit. An override
 * without a valid {@code expires}, or past it, is ignored. An owner should have one
 * override: of several that have not expired, which one applies is not defined.
 *
 * <p>Counting reads {@code TEST_INFO} through a {@code {owner.sub, owner.iss, started}}
 * index. Without it each count scans every run of the window, which takes seconds on a
 * production sized collection, so no budget is applied until the index is known to exist.
 *
 * <p>The budget is a guard on what the server stores and runs, not an exact quota:
 * <ul>
 * <li>A run counts for as long as it is in {@code TEST_INFO}, so an owner who deletes a plan
 * gets the budget of its runs back.
 * <li>The check and the creation of the run are not one operation, so requests made at the
 * same moment can take an owner a few runs over a limit.
 * </ul>
 */
@Service
public class RunBudgetService {

	/** What the budget needs to know about the runs and overrides in the database. */
	interface RunHistory {
		/** @return the number of runs the owner has created since a point in time */
		long countSince(Map<String, String> owner, Instant since);

		/** @return when the owner's run after the {@code skip} oldest ones since a point in time started */
		Optional<Instant> startedOfRunSince(Map<String, String> owner, Instant since, long skip);

		/** @return the override documents stored for the owner */
		List<Document> overrides(Map<String, String> owner);

		/**
		 * Makes sure the index the counts read through exists, without waiting for it.
		 *
		 * @param whenReady run once the counts can read through the index
		 */
		void ensureIndexInBackground(Runnable whenReady);
	}

	/**
	 * A run that is over a limit.
	 *
	 * @param window     the rolling window of the limit
	 * @param limit      the number of runs allowed in the window
	 * @param used       the number of runs the owner already has in the window
	 * @param retryAfter how long until the owner may create a run again
	 */
	public record Overrun(Duration window, long limit, long used, Duration retryAfter) {
	}

	/**
	 * How many of the runs a limit allows an owner has created within its window.
	 *
	 * @param window     the rolling window of the limit
	 * @param limit      the number of runs allowed in the window
	 * @param used       the number of runs the owner has in the window
	 * @param retryAfter how long until the owner is under the limit again; null while it is under it
	 */
	public record Usage(Duration window, long limit, long used, Duration retryAfter) {
	}

	/** The limits that apply to one owner; 0 is no limit. */
	record Limits(long perHour, long perWeek) {
	}

	static final String OVERRIDE_COLLECTION = "RUN_BUDGET_OVERRIDE";

	private static final Duration HOUR = Duration.ofHours(1);
	private static final Duration WEEK = Duration.ofDays(7);

	private static final String SELF_HOSTING_URL = "https://gitlab.com/openid/conformance-suite/-/wikis/Developers/Build-&-Run";

	private static final Document INDEX_KEY = new Document("owner.sub", 1).append("owner.iss", 1).append("started", 1);

	private static final Logger logger = LoggerFactory.getLogger(RunBudgetService.class);

	private final Limits defaults;
	private final String version;
	private final RunHistory history;
	private final Clock clock;

	private volatile boolean indexReady;

	@Autowired
	public RunBudgetService(@Value("${fintechlabs.run_budget.per_hour:0}") long perHour,
			@Value("${fintechlabs.run_budget.per_week:0}") long perWeek,
			@Value("${fintechlabs.version}") String version,
			MongoTemplate mongoTemplate) {
		this(perHour, perWeek, version, new MongoRunHistory(mongoTemplate), Clock.systemUTC());
	}

	RunBudgetService(long perHour, long perWeek, String version, RunHistory history, Clock clock) {
		this.defaults = new Limits(perHour, perWeek);
		this.version = version;
		this.history = history;
		this.clock = clock;
	}

	private boolean enabled() {
		return defaults.perHour() > 0 || defaults.perWeek() > 0;
	}

	/**
	 * Works out whether the run an owner is about to create is over one of its limits.
	 *
	 * <p>A failure to read the database lets the run through: the budget protects the
	 * server from load, and is not worth refusing a tester over.
	 *
	 * @param owner the {@code sub} and {@code iss} of the user creating the run
	 * @param admin whether that user is an admin; admins have no budget
	 * @return the limit the run is over, or empty if the run may be created
	 */
	public Optional<Overrun> check(Map<String, String> owner, boolean admin) {
		if (!applies(owner, admin)) {
			return Optional.empty();
		}
		try {
			Instant now = clock.instant();
			// an owner over both limits has to wait for the later of the two
			Optional<Overrun> overrun = usageAt(owner, now).stream()
				.filter(usage -> usage.retryAfter() != null)
				.map(usage -> new Overrun(usage.window(), usage.limit(), usage.used(), usage.retryAfter()))
				.max(Comparator.comparing(Overrun::retryAfter));
			overrun.ifPresent(o -> logger.info("Run budget: refusing a run for owner sub={} iss={}: {} runs in the last {} hours, "
				+ "limit {}, retry after {}s", owner.get("sub"), owner.get("iss"), o.used(), o.window().toHours(), o.limit(),
				o.retryAfter().toSeconds()));
			return overrun;
		} catch (RuntimeException e) {
			logger.warn("Run budget: could not check the runs of owner {}; the run is allowed", owner, e);
			return Optional.empty();
		}
	}

	/**
	 * @param owner the {@code sub} and {@code iss} of a user
	 * @param admin whether that user is an admin; admins have no budget
	 * @return for each limit that applies to the owner, how much of it is used and, once it
	 *     is reached, how long the owner has to wait; empty when none applies or the database
	 *     could not be read
	 */
	public List<Usage> usage(Map<String, String> owner, boolean admin) {
		if (!applies(owner, admin)) {
			return List.of();
		}
		try {
			return usageAt(owner, clock.instant());
		} catch (RuntimeException e) {
			logger.warn("Run budget: could not count the runs of owner {}", owner, e);
			return List.of();
		}
	}

	private boolean applies(Map<String, String> owner, boolean admin) {
		return enabled() && indexReady && !admin && owner != null;
	}

	/** @return the owner's runs within the window of each limit that applies to it, the hour first */
	private List<Usage> usageAt(Map<String, String> owner, Instant now) {
		Limits limits = limitsFor(owner, now);
		List<Usage> usage = new ArrayList<>();
		if (limits.perHour() > 0) {
			usage.add(usageOf(owner, now, HOUR, limits.perHour()));
		}
		if (limits.perWeek() > 0) {
			usage.add(usageOf(owner, now, WEEK, limits.perWeek()));
		}
		return usage;
	}

	private Limits limitsFor(Map<String, String> owner, Instant now) {
		for (Document override : history.overrides(owner)) {
			Instant expires;
			try {
				expires = Instant.parse(override.getString("expires"));
			} catch (DateTimeParseException | NullPointerException | ClassCastException e) {
				logger.warn("Run budget: ignoring the override {} as its 'expires' is not an ISO-8601 instant", override);
				continue;
			}
			if (now.isBefore(expires)) {
				return new Limits(limit(override, "perHour", defaults.perHour()), limit(override, "perWeek", defaults.perWeek()));
			}
		}
		return defaults;
	}

	private static long limit(Document override, String field, long defaultLimit) {
		Object value = override.get(field);
		if (value == null) {
			return defaultLimit;
		}
		// a whole number of any numeric type: mongosh stores a number typed by hand as a double
		if (value instanceof Number number) {
			double limit = number.doubleValue();
			if (limit >= 0 && limit == Math.rint(limit) && limit <= Integer.MAX_VALUE) {
				return number.longValue();
			}
		}
		logger.warn("Run budget: the '{}' of the override {} is not a whole number that is 0 or more; the server's limit of {} applies",
			field, override, defaultLimit);
		return defaultLimit;
	}

	private Usage usageOf(Map<String, String> owner, Instant now, Duration window, long limit) {
		Instant since = now.minus(window);
		long used = history.countSince(owner, since);
		if (used < limit) {
			return new Usage(window, limit, used, null);
		}
		// the owner is back under the limit once all but (limit - 1) of the runs have left the window
		Duration retryAfter = history.startedOfRunSince(owner, since, used - limit)
			.map(started -> Duration.between(now, started.plus(window)))
			.map(wait -> wait.plusNanos(999_999_999).truncatedTo(ChronoUnit.SECONDS))
			.filter(wait -> wait.compareTo(Duration.ofSeconds(1)) > 0)
			.orElse(Duration.ofSeconds(1));
		return new Usage(window, limit, used, retryAfter);
	}

	/**
	 * @param overrun the limit a run was over
	 * @return what to tell the user whose run was refused
	 */
	public String describe(Overrun overrun) {
		String window = overrun.window().equals(HOUR) ? "hour" : "7 days";
		return "You have created " + overrun.used() + " test modules in the last " + window + " and this server allows "
			+ overrun.limit() + ". You can create more in " + describe(overrun.retryAfter()) + ". "
			+ "This server is for interactive testing and for certification; to run the conformance suite from an "
			+ "automated build, please run your own copy from the published docker images (image tag " + imageTag()
			+ " is the release this server is based on): " + SELF_HOSTING_URL;
	}

	/**
	 * @return the tag of the published docker image of the release this server's version names; a
	 *     server built from a later commit than that release differs from the image
	 */
	public String imageTag() {
		return "release-v" + version;
	}

	/**
	 * @return where running your own copy of the conformance suite is documented
	 */
	public String selfHostingUrl() {
		return SELF_HOSTING_URL;
	}

	private static String describe(Duration wait) {
		if (wait.compareTo(Duration.ofMinutes(2)) < 0) {
			return wait.toSeconds() + " seconds";
		}
		// rounded up, so that waiting for as long as the message says is long enough
		if (wait.compareTo(Duration.ofHours(2)) < 0) {
			return Math.ceilDiv(wait.toSeconds(), 60) + " minutes";
		}
		return Math.ceilDiv(wait.toSeconds(), 3600) + " hours";
	}

	void markIndexReady() {
		indexReady = true;
	}

	/**
	 * The index is built on a thread of its own and not with the indexes of
	 * {@code DBTestInfoService.createIndexes()}: see {@link BackgroundIndexBuild}.
	 */
	@PostConstruct
	private void ensureIndexInBackground() {
		if (!enabled()) {
			return;
		}
		logger.info("Run budget is on: {} runs per hour, {} per 7 days (0 = no limit); it is applied once TEST_INFO has its index",
			defaults.perHour(), defaults.perWeek());
		history.ensureIndexInBackground(() -> {
			markIndexReady();
			logger.info("Run budgets are now applied");
		});
	}

	private static final class MongoRunHistory implements RunHistory {
		private final MongoTemplate mongoTemplate;

		MongoRunHistory(MongoTemplate mongoTemplate) {
			this.mongoTemplate = mongoTemplate;
		}

		private static Bson ownedBy(Map<String, String> owner) {
			return Filters.and(Filters.eq("owner.sub", owner.get("sub")), Filters.eq("owner.iss", owner.get("iss")));
		}

		private static Bson runsSince(Map<String, String> owner, Instant since) {
			// 'started' is stored as an ISO-8601 string, which sorts in time order to within a second
			return Filters.and(ownedBy(owner), Filters.gte("started", since.toString()));
		}

		@Override
		public long countSince(Map<String, String> owner, Instant since) {
			return mongoTemplate.getCollection(DBTestInfoService.COLLECTION).countDocuments(runsSince(owner, since));
		}

		@Override
		public Optional<Instant> startedOfRunSince(Map<String, String> owner, Instant since, long skip) {
			Document run = mongoTemplate.getCollection(DBTestInfoService.COLLECTION)
				.find(runsSince(owner, since))
				.sort(Sorts.ascending("started"))
				.skip((int) Math.min(skip, Integer.MAX_VALUE))
				.projection(Projections.include("started"))
				.first();
			return Optional.ofNullable(run).map(document -> Instant.parse(document.getString("started")));
		}

		@Override
		public void ensureIndexInBackground(Runnable whenReady) {
			BackgroundIndexBuild.start("run-budget-index", mongoTemplate, DBTestInfoService.COLLECTION, INDEX_KEY, whenReady,
				"run budgets are not applied");
		}

		@Override
		public List<Document> overrides(Map<String, String> owner) {
			return mongoTemplate.getCollection(OVERRIDE_COLLECTION)
				.find(ownedBy(owner))
				.into(new ArrayList<>());
		}
	}
}
