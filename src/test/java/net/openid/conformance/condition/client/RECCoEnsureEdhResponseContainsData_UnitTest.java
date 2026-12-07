package net.openid.conformance.condition.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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
public class RECCoEnsureEdhResponseContainsData_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private RECCoEnsureEdhResponseContainsData cond;

	@BeforeEach
	public void setUp() {
		cond = new RECCoEnsureEdhResponseContainsData();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
	}

	private void putResponse(String bodyJson) {
		JsonObject full = new JsonObject();
		full.addProperty("status", 200);
		if (bodyJson != null) {
			full.add("body_json", JsonParser.parseString(bodyJson));
		}
		env.putObject("resource_endpoint_response_full", full);
	}

	@Test
	public void testEvaluate_withData() {
		putResponse("{\"mpan\": \"1200000000001\", \"readings\": [{\"consumption_kwh\": 0.25}]}");
		cond.execute(env);
	}

	@Test
	public void testEvaluate_emptyObject() {
		putResponse("{}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void testEvaluate_noJsonBody() {
		putResponse(null);
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
