package net.openid.conformance.condition.as;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.openid.conformance.condition.Condition.ConditionResult;
import net.openid.conformance.condition.ConditionError;
import net.openid.conformance.condition.rs.RECCoRsPathConstants;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
public class RECCoAddMeterPointToAuthorizationDetailsInTokenResponse_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private RECCoAddMeterPointToAuthorizationDetailsInTokenResponse cond;

	@BeforeEach
	public void setUp() {
		cond = new RECCoAddMeterPointToAuthorizationDetailsInTokenResponse();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
	}

	@Test
	public void testEvaluate_addsMpanWithoutTouchingRequestCopy() {
		JsonArray requested = JsonParser.parseString("[{\"type\": \"smart_meter_data\"}]").getAsJsonArray();
		JsonObject tokenEndpointResponse = new JsonObject();
		// same instance, as RARSupport.AddRarToTokenEndpointResponse does
		tokenEndpointResponse.add("authorization_details", requested);
		env.putObject("token_endpoint_response", tokenEndpointResponse);

		cond.execute(env);

		JsonArray granted = env.getObject("token_endpoint_response").getAsJsonArray("authorization_details");
		assertEquals(RECCoRsPathConstants.RECCO_TEST_MPAN,
			OIDFJSON.getString(granted.get(0).getAsJsonObject().get("verified_MPAN")));
		assertFalse(requested.get(0).getAsJsonObject().has("verified_MPAN"));
	}

	@Test
	public void testEvaluate_missingAuthorizationDetails() {
		env.putObject("token_endpoint_response", new JsonObject());
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
