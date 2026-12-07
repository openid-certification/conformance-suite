package net.openid.conformance.condition.as;

import com.google.gson.JsonObject;
import net.openid.conformance.condition.Condition.ConditionResult;
import net.openid.conformance.condition.ConditionError;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.testmodule.Environment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
public class RECCoValidateRequestObjectLifetime_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private RECCoValidateRequestObjectLifetime cond;

	@BeforeEach
	public void setUp() {
		cond = new RECCoValidateRequestObjectLifetime();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
	}

	private void putRequestObject(Long nbf, Long exp) {
		JsonObject claims = new JsonObject();
		if (nbf != null) {
			claims.addProperty("nbf", nbf);
		}
		if (exp != null) {
			claims.addProperty("exp", exp);
		}
		JsonObject requestObject = new JsonObject();
		requestObject.add("claims", claims);
		env.putObject("authorization_request_object", requestObject);
	}

	@Test
	public void testEvaluate_valid() {
		long now = Instant.now().getEpochSecond();
		putRequestObject(now, now + 300);
		cond.execute(env);
	}

	@Test
	public void testEvaluate_exactlyTenMinutesIsValid() {
		long now = Instant.now().getEpochSecond();
		putRequestObject(now, now + 600);
		cond.execute(env);
	}

	@Test
	public void testEvaluate_lifetimeOverTenMinutes() {
		long now = Instant.now().getEpochSecond();
		putRequestObject(now, now + 601);
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void testEvaluate_expBeforeNbf() {
		long now = Instant.now().getEpochSecond();
		putRequestObject(now, now - 1);
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void testEvaluate_nbfTooFarInPast() {
		long now = Instant.now().getEpochSecond();
		putRequestObject(now - 3600, now - 3600 + 300);
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void testEvaluate_nbfInFuture() {
		long now = Instant.now().getEpochSecond();
		putRequestObject(now + 3600, now + 3600 + 300);
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void testEvaluate_missingNbf() {
		long now = Instant.now().getEpochSecond();
		putRequestObject(null, now + 300);
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void testEvaluate_missingExp() {
		long now = Instant.now().getEpochSecond();
		putRequestObject(now, null);
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
