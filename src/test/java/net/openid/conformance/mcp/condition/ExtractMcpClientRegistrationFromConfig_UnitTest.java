package net.openid.conformance.mcp.condition;

import com.google.gson.JsonObject;
import net.openid.conformance.condition.Condition.ConditionResult;
import net.openid.conformance.condition.ConditionError;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
public class ExtractMcpClientRegistrationFromConfig_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private ExtractMcpClientRegistrationFromConfig cond;

	@BeforeEach
	public void setUp() {
		cond = new ExtractMcpClientRegistrationFromConfig();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
	}

	@Test
	public void singleRedirectUriIsWrappedInArray() {
		env.putObject("config", McpTestData.json("{\"client\": {\"client_id\": \"test-client-id\", \"redirect_uri\": \"https://client.test.example/cb\"}}"));
		cond.execute(env);
		JsonObject client = env.getObject("client");
		assertThat(OIDFJSON.getString(client.get("client_id"))).isEqualTo("test-client-id");
		assertThat(client.getAsJsonArray("redirect_uris")).hasSize(1);
		assertThat(OIDFJSON.getString(client.getAsJsonArray("redirect_uris").get(0))).isEqualTo("https://client.test.example/cb");
	}

	@Test
	public void bothFormsAreMerged() {
		env.putObject("config", McpTestData.json("{\"client\": {\"client_id\": \"test-client-id\", \"redirect_uris\": [\"https://client.test.example/a\"], \"redirect_uri\": \"https://client.test.example/b\"}}"));
		cond.execute(env);
		assertThat(env.getObject("client").getAsJsonArray("redirect_uris")).hasSize(2);
	}

	@Test
	public void missingClientSectionFails() {
		env.putObject("config", McpTestData.json("{}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void missingClientIdFails() {
		env.putObject("config", McpTestData.json("{\"client\": {\"redirect_uri\": \"https://client.test.example/cb\"}}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void noRedirectUriFails() {
		env.putObject("config", McpTestData.json("{\"client\": {\"client_id\": \"test-client-id\"}}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void nonStringRedirectUriFails() {
		env.putObject("config", McpTestData.json("{\"client\": {\"client_id\": \"test-client-id\", \"redirect_uris\": [1]}}"));
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
