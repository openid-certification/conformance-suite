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

import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
public class RECCoEnsureClientAssertionJtiIsNew_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private RECCoEnsureClientAssertionJtiIsNew cond;

	@BeforeEach
	public void setUp() {
		cond = new RECCoEnsureClientAssertionJtiIsNew();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
	}

	private void putClientAssertion(String jti) {
		JsonObject claims = new JsonObject();
		if (jti != null) {
			claims.addProperty("jti", jti);
		}
		JsonObject clientAssertion = new JsonObject();
		clientAssertion.add("claims", claims);
		env.putObject("client_assertion", clientAssertion);
	}

	@Test
	public void testEvaluate_distinctJtisPass() {
		putClientAssertion("jti-1");
		cond.execute(env);
		putClientAssertion("jti-2");
		cond.execute(env);
	}

	@Test
	public void testEvaluate_reusedJtiFails() {
		putClientAssertion("jti-1");
		cond.execute(env);
		putClientAssertion("jti-1");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void testEvaluate_missingJtiFails() {
		putClientAssertion(null);
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
