package net.openid.conformance.openid.ssf.conditions.as;

import com.google.gson.JsonObject;
import net.openid.conformance.condition.Condition;
import net.openid.conformance.condition.ConditionError;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
public class OIDSSFRegisterTlsClientAuthSubject_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private OIDSSFRegisterTlsClientAuthSubject createCondition() {
		OIDSSFRegisterTlsClientAuthSubject condition = new OIDSSFRegisterTlsClientAuthSubject();
		condition.setProperties("UNIT-TEST", eventLog, Condition.ConditionResult.FAILURE);
		return condition;
	}

	private void prepareEnv(JsonObject clientConfig) {
		JsonObject config = new JsonObject();
		config.add("client", clientConfig);
		env.putObject("config", config);
		JsonObject client = new JsonObject();
		client.addProperty("client_id", "ssf-test-client");
		env.putObject("client", client);
	}

	@Test
	void shouldCopyTheSingleConfiguredSubjectToTheClient() {
		JsonObject clientConfig = new JsonObject();
		clientConfig.addProperty("tls_client_auth_san_dns", "receiver.example.com");
		clientConfig.addProperty("tls_client_auth_subject_dn", " ");
		prepareEnv(clientConfig);

		assertDoesNotThrow(() -> createCondition().execute(env));

		JsonObject client = env.getObject("client");
		assertEquals("receiver.example.com", OIDFJSON.getString(client.get("tls_client_auth_san_dns")));
		assertFalse(client.has("tls_client_auth_subject_dn"));
	}

	@Test
	void shouldFailWhenNoSubjectIsConfigured() {
		prepareEnv(new JsonObject());

		assertThrows(ConditionError.class, () -> createCondition().execute(env));
	}

	@Test
	void shouldFailWhenMoreThanOneSubjectIsConfigured() {
		JsonObject clientConfig = new JsonObject();
		clientConfig.addProperty("tls_client_auth_subject_dn", "CN=receiver");
		clientConfig.addProperty("tls_client_auth_san_dns", "receiver.example.com");
		prepareEnv(clientConfig);

		assertThrows(ConditionError.class, () -> createCondition().execute(env));
	}
}
