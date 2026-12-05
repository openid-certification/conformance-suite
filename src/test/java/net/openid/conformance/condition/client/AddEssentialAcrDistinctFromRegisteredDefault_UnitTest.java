package net.openid.conformance.condition.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.openid.conformance.condition.Condition.ConditionResult;
import net.openid.conformance.condition.ConditionError;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.testmodule.Environment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AddEssentialAcrDistinctFromRegisteredDefault_UnitTest {
	private final Environment env = new Environment();
	private final AddEssentialAcrDistinctFromRegisteredDefault condition = new AddEssentialAcrDistinctFromRegisteredDefault();

	@BeforeEach
	void setup() {
		condition.setProperties("UNIT-TEST", BsonEncoding.testInstanceEventLog(), ConditionResult.FAILURE);
		env.putObjectFromJsonString("dynamic_registration_request", "{\"default_acr_values\":[\"A\"]}");
		env.putString("requested_acr", "B");
		env.putObject("authorization_endpoint_request", new JsonObject());
	}

	@Test
	void requestsOnlyTheIndividualAcr() {
		env.putObjectFromJsonString("client", "{\"default_acr_values\":[\"A\"]}");
		condition.execute(env);
		assertEquals(JsonParser.parseString("{\"value\":\"B\",\"essential\":true}"),
			env.getElementFromObject("authorization_endpoint_request", "claims.id_token.acr"));
		assertFalse(env.getObject("authorization_endpoint_request").has("acr_values"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"default_acr_values\":[\"B\"]}", "{\"default_acr_values\":[\"A\",\"B\"]}" })
	void cannotExercisePrecedenceWithoutTheRegisteredDefault(String registeredClient) {
		env.putObjectFromJsonString("client", registeredClient);
		assertThrows(ConditionError.class, () -> condition.execute(env));
	}
}
