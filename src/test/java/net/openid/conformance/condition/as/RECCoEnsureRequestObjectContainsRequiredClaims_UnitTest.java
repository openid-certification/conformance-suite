package net.openid.conformance.condition.as;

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
public class RECCoEnsureRequestObjectContainsRequiredClaims_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private RECCoEnsureRequestObjectContainsRequiredClaims cond;

	private JsonObject claims;

	@BeforeEach
	public void setUp() {
		cond = new RECCoEnsureRequestObjectContainsRequiredClaims();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);

		claims = JsonParser.parseString("""
			{
			  "response_type": "code",
			  "client_id": "atp-client",
			  "redirect_uri": "https://atp.example.com/cb",
			  "scope": "openid",
			  "state": "abc",
			  "code_challenge": "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
			  "code_challenge_method": "S256",
			  "authorization_details": [{"type": "smart_meter_data", "edh_server_id": "https://edh.example.com"}]
			}
			""").getAsJsonObject();
	}

	private void putRequestObject() {
		JsonObject requestObject = new JsonObject();
		requestObject.add("claims", claims);
		env.putObject("authorization_request_object", requestObject);
	}

	@Test
	public void testEvaluate_valid() {
		putRequestObject();
		cond.execute(env);
	}

	@Test
	public void testEvaluate_missingAuthorizationDetails() {
		claims.remove("authorization_details");
		putRequestObject();
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void testEvaluate_emptyAuthorizationDetails() {
		claims.add("authorization_details", JsonParser.parseString("[]"));
		putRequestObject();
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void testEvaluate_missingState() {
		claims.remove("state");
		putRequestObject();
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void testEvaluate_plainCodeChallengeMethod() {
		claims.addProperty("code_challenge_method", "plain");
		putRequestObject();
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
