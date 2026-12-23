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
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
public class GenerateMcpServerDocuments_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private GenerateMcpServerDocuments cond;

	@BeforeEach
	public void setUp() {
		cond = new GenerateMcpServerDocuments();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putObject("server_public_jwks", new JsonObject());
		env.putString("base_url", McpTestData.BASE_URL + "/");
	}

	@Test
	public void wellKnownPrm() {
		env.putString("mcp_resource_metadata_location", "well_known");
		cond.execute(env);

		assertThat(env.getString("issuer")).isEqualTo(McpTestData.ISSUER);
		assertThat(env.getString("mcp_endpoint_url")).isEqualTo(McpTestData.MCP_ENDPOINT);
		assertThat(env.getString("resource_metadata_url"))
			.isEqualTo("https://suite.test.example:8443/.well-known/oauth-protected-resource/test/a/mcp-test/mcp");
		assertThat(env.getString("mcp_required_scope")).isEqualTo("mcp:tools");

		JsonObject prm = env.getObject(GenerateMcpServerDocuments.PRM_KEY);
		assertThat(OIDFJSON.getString(prm.get("resource"))).isEqualTo(McpTestData.MCP_ENDPOINT);
		assertThat(prm.getAsJsonArray("authorization_servers")).hasSize(1);
		assertThat(OIDFJSON.getString(prm.getAsJsonArray("authorization_servers").get(0))).isEqualTo(McpTestData.ISSUER);

		JsonObject server = env.getObject("server");
		assertThat(OIDFJSON.getString(server.get("issuer"))).isEqualTo(McpTestData.ISSUER);
		assertThat(OIDFJSON.getString(server.get("authorization_endpoint"))).isEqualTo(McpTestData.BASE_URL + "/authorize");
		assertThat(OIDFJSON.getString(server.get("token_endpoint"))).isEqualTo(McpTestData.BASE_URL + "/token");
		assertThat(OIDFJSON.getString(server.get("jwks_uri"))).isEqualTo(McpTestData.BASE_URL + "/jwks");
		assertThat(OIDFJSON.getString(server.getAsJsonArray("code_challenge_methods_supported").get(0))).isEqualTo("S256");
		assertThat(OIDFJSON.getBoolean(server.get("authorization_response_iss_parameter_supported"))).isTrue();
	}

	@Test
	public void alternatePrmLocation() {
		env.putString("mcp_resource_metadata_location", "resource_metadata_only");
		cond.execute(env);

		// the issuer always has a path component, so the metadata is never published at the host root
		assertThat(env.getString("issuer")).isEqualTo(McpTestData.ISSUER);
		assertThat(env.getString("resource_metadata_url")).isEqualTo(McpTestData.BASE_URL + "/resource-metadata.json");
	}

	@Test
	public void unknownVariantValueFails() {
		env.putString("mcp_resource_metadata_location", "sideways");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
