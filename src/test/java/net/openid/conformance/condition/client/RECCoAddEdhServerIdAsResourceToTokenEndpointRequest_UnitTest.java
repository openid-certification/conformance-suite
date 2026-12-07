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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
public class RECCoAddEdhServerIdAsResourceToTokenEndpointRequest_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private RECCoAddEdhServerIdAsResourceToTokenEndpointRequest cond;

	@BeforeEach
	public void setUp() {
		cond = new RECCoAddEdhServerIdAsResourceToTokenEndpointRequest();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putObject("token_endpoint_request_form_parameters", new JsonObject());
	}

	private void putRar(String payloadJson) {
		JsonObject rar = new JsonObject();
		rar.add("payload", JsonParser.parseString(payloadJson));
		env.putObject("rar", rar);
	}

	@Test
	public void testEvaluate_addsResource() {
		putRar("[{\"type\": \"recco_smart_meter_data\", \"edh_server_id\": \"https://edh.example.com\"}]");
		cond.execute(env);
		assertEquals("https://edh.example.com", env.getString("token_endpoint_request_form_parameters", "resource"));
	}

	@Test
	public void testEvaluate_missingEdhServerId() {
		putRar("[{\"type\": \"recco_smart_meter_data\"}]");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
