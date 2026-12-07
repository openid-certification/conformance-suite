package net.openid.conformance.condition.as;

import com.google.gson.JsonArray;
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
public class RECCoValidateTokenRequestResourceParameter_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private RECCoValidateTokenRequestResourceParameter cond;

	@BeforeEach
	public void setUp() {
		cond = new RECCoValidateTokenRequestResourceParameter();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);

		JsonArray rar = JsonParser.parseString("""
			[
			  {"type": "smart_meter_data", "edh_server_id": "https://edh-a.example.com"},
			  {"type": "smart_meter_data", "edh_server_id": "https://edh-b.example.com"}
			]
			""").getAsJsonArray();
		JsonObject richAuthorizationRequest = new JsonObject();
		richAuthorizationRequest.add("rar", rar);
		env.putObject("rich_authorization_request", richAuthorizationRequest);
	}

	private void putTokenRequestFormParams(String json) {
		JsonObject tokenEndpointRequest = new JsonObject();
		tokenEndpointRequest.add("body_form_params", JsonParser.parseString(json));
		env.putObject("token_endpoint_request", tokenEndpointRequest);
	}

	@Test
	public void testEvaluate_matchingResource() {
		putTokenRequestFormParams("{\"grant_type\": \"authorization_code\", \"resource\": \"https://edh-b.example.com\"}");
		cond.execute(env);
	}

	@Test
	public void testEvaluate_missingResource() {
		putTokenRequestFormParams("{\"grant_type\": \"authorization_code\"}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void testEvaluate_multipleResources() {
		// the dispatcher turns a repeated form parameter into an array
		putTokenRequestFormParams("{\"grant_type\": \"authorization_code\", \"resource\": [\"https://edh-a.example.com\", \"https://edh-b.example.com\"]}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void testEvaluate_unknownResource() {
		putTokenRequestFormParams("{\"grant_type\": \"authorization_code\", \"resource\": \"https://edh-c.example.com\"}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
