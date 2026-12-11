package net.openid.conformance.condition.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.openid.conformance.condition.Condition;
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
public class CheckErrorFromParEndpointResponseErrorInvalidClient_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private CheckErrorFromParEndpointResponseErrorInvalidClient cond;

	@BeforeEach
	public void setUp() {
		cond = new CheckErrorFromParEndpointResponseErrorInvalidClient();
		cond.setProperties("UNIT-TEST", eventLog, Condition.ConditionResult.INFO);
	}

	private void putParResponse(String bodyJson) {
		JsonObject response = new JsonObject();
		response.add("body_json", JsonParser.parseString(bodyJson).getAsJsonObject());
		env.putObject(CallPAREndpoint.RESPONSE_KEY, response);
	}

	@Test
	public void testEvaluate_invalidClient() {
		putParResponse("{\"error\":\"invalid_client\"}");
		cond.execute(env);
	}

	@Test
	public void testEvaluate_unexpectedError() {
		putParResponse("{\"error\":\"invalid_request\"}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void testEvaluate_missingError() {
		putParResponse("{\"request_uri\":\"urn:ietf:params:oauth:request_uri:abc\",\"expires_in\":60}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
