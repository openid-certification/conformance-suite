package net.openid.conformance.condition.as;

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
public class RECCoEnsureFapiInteractionIdIsNew_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private RECCoEnsureFapiInteractionIdIsNew cond;

	@BeforeEach
	public void setUp() {
		cond = new RECCoEnsureFapiInteractionIdIsNew();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
	}

	@Test
	public void testEvaluate_distinctIdsPass() {
		env.putString("fapi_interaction_id", "c770aef3-6784-41f7-8e0e-ff5f97bddb3a");
		cond.execute(env);
		env.putString("fapi_interaction_id", "3b2f1c1e-1a0e-4b5f-9a5e-6f3c2d1b0a99");
		cond.execute(env);
	}

	@Test
	public void testEvaluate_reusedIdFails() {
		env.putString("fapi_interaction_id", "c770aef3-6784-41f7-8e0e-ff5f97bddb3a");
		cond.execute(env);
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void testEvaluate_missingIdFails() {
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
