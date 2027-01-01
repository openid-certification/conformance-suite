package net.openid.conformance.info;

import com.mongodb.MongoCommandException;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.time.Duration;

/**
 * Makes sure a collection has an index without anything waiting for it.
 *
 * <p>For an index of a collection that can be large, which is {@code TEST_INFO}: building
 * one on a production sized collection - millions of documents, tens of gigabytes - takes
 * minutes, longer than the pod's liveness probe allows a startup to take, so declaring it
 * with the suite's other indexes in {@code DBTestInfoService.createIndexes()}, which are
 * built before the server accepts its first request, would have the deployment killed and
 * restarted mid-build, for ever.
 *
 * <p>A deployment big enough for that to matter can build the index out of band before the
 * release goes out, off peak, with {@code mongosh} on the pod
 * ({@code db.TEST_INFO.createIndex({started: 1})}), and this then creates nothing. On every
 * other deployment - a laptop, a review environment, a fresh install - it is a second of
 * work nobody has to remember to do.
 */
public final class BackgroundIndexBuild {

	/** What {@code createIndex} fails with when the key is already indexed under another name. */
	private static final int INDEX_OPTIONS_CONFLICT = 85;

	private static final Logger logger = LoggerFactory.getLogger(BackgroundIndexBuild.class);

	private BackgroundIndexBuild() {
	}

	/**
	 * Starts a thread that makes sure a collection has an index, and returns at once. The
	 * thread is a daemon: an index build is never worth holding a shutdown up for, and the
	 * next startup picks up where this one left off.
	 *
	 * @param threadName    the name of the thread
	 * @param mongoTemplate the database
	 * @param collection    the collection to index
	 * @param key           the key of the index
	 * @param whenReady     run on that thread once the index can be read through; not run if
	 *                      the index could not be created
	 * @param withoutIt     what the deployment is left with if the index cannot be created,
	 *                      for the log
	 */
	public static void start(String threadName, MongoTemplate mongoTemplate, String collection, Document key,
			Runnable whenReady, String withoutIt) {
		Thread thread = new Thread(() -> ensure(mongoTemplate, collection, key, whenReady, withoutIt), threadName);
		thread.setDaemon(true);
		thread.start();
	}

	/** Runs on a thread of its own; must not throw, there is nobody to catch it. */
	private static void ensure(MongoTemplate mongoTemplate, String collection, Document key, Runnable whenReady, String withoutIt) {
		long startedAt = System.nanoTime();
		logger.info("Ensuring {} has the {} index; this is a no-op where it has been built already, and minutes "
			+ "of work on a large collection where it has not", collection, key.toJson());
		try {
			try {
				// a no-op when the index exists, and waits for a build of it that another instance has started
				mongoTemplate.getCollection(collection).createIndex(key);
			} catch (MongoCommandException e) {
				// The key is already indexed, under a name other than the one MongoDB derives
				// from it today: production has a {started: 1} index named 'started'.
				if (e.getErrorCode() != INDEX_OPTIONS_CONFLICT) {
					throw e;
				}
			}
			logger.info("{} has the {} index (took {}ms)", collection, key.toJson(), tookMillis(startedAt));
			whenReady.run();
		} catch (RuntimeException e) {
			logger.warn("Could not create the {} index of {} after {}ms; {}", key.toJson(), collection,
				tookMillis(startedAt), withoutIt, e);
		}
	}

	private static long tookMillis(long startedAt) {
		return Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
	}
}
