package net.openid.conformance.mcp.condition;

import com.google.gson.JsonObject;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
public class ValidateMcpProtectedResourceMetadata_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private ValidateMcpProtectedResourceMetadata cond;

	@BeforeEach
	public void setUp() {
		cond = new ValidateMcpProtectedResourceMetadata();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putString("mcp_endpoint_url", McpTestData.MCP_ENDPOINT);
	}

	private void prm(String json) {
		env.putObject("oauth_protected_resource_metadata", McpTestData.json(json));
	}

	@Test
	public void validMetadataPasses() {
		prm("{\"resource\": \"" + McpTestData.MCP_ENDPOINT + "\", \"authorization_servers\": [\"" + McpTestData.ISSUER + "\"], \"scopes_supported\": [\"mcp:tools\"]}");
		cond.execute(env);
		assertThat(env.getString("mcp_authorization_server_issuer")).isEqualTo(McpTestData.ISSUER);
	}

	@Test
	public void trailingSlashOnResourceIsToleratedWithNote() {
		prm("{\"resource\": \"" + McpTestData.MCP_ENDPOINT + "/\", \"authorization_servers\": [\"" + McpTestData.ISSUER + "\"]}");
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void firstOfSeveralServersIsUsed() {
		prm("{\"resource\": \"" + McpTestData.MCP_ENDPOINT + "\", \"authorization_servers\": [\"" + McpTestData.ISSUER + "\", \"https://other-as.test.example\"]}");
		cond.execute(env);
		assertThat(env.getString("mcp_authorization_server_issuer")).isEqualTo(McpTestData.ISSUER);
	}

	@Test
	public void missingResourceFails() {
		prm("{\"authorization_servers\": [\"" + McpTestData.ISSUER + "\"]}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void wrongResourceFails() {
		prm("{\"resource\": \"https://other.test.example/mcp\", \"authorization_servers\": [\"" + McpTestData.ISSUER + "\"]}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void emptyAuthorizationServersFails() {
		prm("{\"resource\": \"" + McpTestData.MCP_ENDPOINT + "\", \"authorization_servers\": []}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void missingAuthorizationServersFails() {
		prm("{\"resource\": \"" + McpTestData.MCP_ENDPOINT + "\"}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void issuerWithQueryFails() {
		prm("{\"resource\": \"" + McpTestData.MCP_ENDPOINT + "\", \"authorization_servers\": [\"" + McpTestData.ISSUER + "?x=1\"]}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void nonHttpIssuerFails() {
		prm("{\"resource\": \"" + McpTestData.MCP_ENDPOINT + "\", \"authorization_servers\": [\"urn:example:as\"]}");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
