package net.openid.conformance.testmodule.capability;

import com.google.gson.JsonObject;
import net.openid.conformance.testmodule.Command;
import net.openid.conformance.testmodule.ConditionCallBuilder;
import net.openid.conformance.testmodule.Environment;

import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * What a capability may use of the test module that hosts it. A capability is a unit of emulated
 * behaviour (endpoints, metadata, state) that is not a test module itself and can be mounted into
 * different module families; it reaches the module only through this interface.
 *
 * <p>The host owns the test: it decides when the test passes, fails or ends. A capability reports
 * what happened through its own listener interface and never finishes the test.
 */
public interface CapabilityHost {

	/** The environment shared with the hosting module. */
	Environment env();

	/** Run a condition call, e.g. {@code host.call(ConditionCallBuilder.stopOnFailure(X.class))}. */
	void call(ConditionCallBuilder call);

	/** Run environment and log-block commands (map and unmap keys, start and end blocks). */
	void call(Command command);

	/**
	 * Run {@code work} as the handling of an incoming request: the test lock is taken for its
	 * duration and released afterwards, unless the test ended meanwhile.
	 */
	<T> T whileRunning(Supplier<T> work);

	/**
	 * Run {@code work} on a background thread after the delay, holding the test lock like
	 * {@link #whileRunning}. Skipped if the test has ended by then.
	 */
	void runInBackground(Callable<?> work, long delay, TimeUnit unit);

	/** Whether the test has finished or was interrupted. */
	boolean isTestOver();

	/** Publish an environment string to the tester on the running-test page. */
	void exposeEnvString(String key, String envObject, String path);

	/** Write an informational entry to the test log. */
	void log(String message, JsonObject details);

	/** Report a request to a path of the capability that it does not serve. */
	Object unexpectedRequest(String path, JsonObject requestParts);

	/** The identifier of the running test, for exceptions that stop it. */
	String testId();
}
