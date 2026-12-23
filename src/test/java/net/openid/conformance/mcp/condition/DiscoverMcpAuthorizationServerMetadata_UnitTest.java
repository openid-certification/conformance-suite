package net.openid.conformance.mcp.condition;

import com.google.gson.JsonObject;
import io.specto.hoverfly.junit.core.Hoverfly;
import io.specto.hoverfly.junit.dsl.HoverflyDsl;
import io.specto.hoverfly.junit5.HoverflyExtension;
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

import static io.specto.hoverfly.junit.core.SimulationSource.dsl;
import static io.specto.hoverfly.junit.dsl.HoverflyDsl.service;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
@ExtendWith(HoverflyExtension.class)
public class DiscoverMcpAuthorizationServerMetadata_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private DiscoverMcpAuthorizationServerMetadata cond;

	private static String metadata(String issuer) {
		return "{\"issuer\":\"" + issuer + "\",\"authorization_endpoint\":\"" + issuer + "/authorize\",\"token_endpoint\":\"" + issuer + "/token\"}";
	}

	@BeforeEach
	public void setUp(Hoverfly hoverfly) {
		hoverfly.simulate(dsl(
			service("as-oauth.test.example")
				.get("/.well-known/oauth-authorization-server/tenant")
				.willReturn(HoverflyDsl.response().status(200).header("Content-Type", "application/json").body(metadata("http://as-oauth.test.example/tenant"))),
			service("as-oidc-legacy.test.example")
				.get("/.well-known/oauth-authorization-server/tenant")
				.willReturn(HoverflyDsl.response().status(404))
				.get("/.well-known/openid-configuration/tenant")
				.willReturn(HoverflyDsl.response().status(404))
				.get("/tenant/.well-known/openid-configuration")
				.willReturn(HoverflyDsl.response().status(200).header("Content-Type", "application/json").body(metadata("http://as-oidc-legacy.test.example/tenant"))),
			service("as-root.test.example")
				.get("/.well-known/oauth-authorization-server")
				.willReturn(HoverflyDsl.response().status(404))
				.get("/.well-known/openid-configuration")
				.willReturn(HoverflyDsl.response().status(200).header("Content-Type", "application/json").body(metadata("http://as-root.test.example"))),
			service("as-wrong-issuer.test.example")
				.get("/.well-known/oauth-authorization-server")
				.willReturn(HoverflyDsl.response().status(200).header("Content-Type", "application/json").body(metadata("http://attacker.test.example"))),
			service("as-none.test.example")
				.get("/.well-known/oauth-authorization-server")
				.willReturn(HoverflyDsl.response().status(404))
				.get("/.well-known/openid-configuration")
				.willReturn(HoverflyDsl.response().status(404))));
		hoverfly.resetJournal();

		cond = new DiscoverMcpAuthorizationServerMetadata();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
	}

	@Test
	public void candidateOrderWithPath() {
		assertThat(DiscoverMcpAuthorizationServerMetadata.candidateUrls("https://as.test.example/tenant/")).containsExactly(
			"https://as.test.example/.well-known/oauth-authorization-server/tenant",
			"https://as.test.example/.well-known/openid-configuration/tenant",
			"https://as.test.example/tenant/.well-known/openid-configuration");
	}

	@Test
	public void candidateOrderWithoutPath() {
		assertThat(DiscoverMcpAuthorizationServerMetadata.candidateUrls("https://as.test.example")).containsExactly(
			"https://as.test.example/.well-known/oauth-authorization-server",
			"https://as.test.example/.well-known/openid-configuration");
	}

	@Test
	public void oauthMetadataWithPathInsertionIsFound() {
		env.putString("mcp_authorization_server_issuer", "http://as-oauth.test.example/tenant");
		cond.execute(env);
		assertThat(OIDFJSON.getString(env.getObject("server").get("issuer"))).isEqualTo("http://as-oauth.test.example/tenant");
		assertThat(OIDFJSON.getInt(env.getObject("discovery_endpoint_response").get("status"))).isEqualTo(200);
	}

	@Test
	public void legacyOidcPathAppendedFormIsLastResort() {
		env.putString("mcp_authorization_server_issuer", "http://as-oidc-legacy.test.example/tenant");
		cond.execute(env);
		assertThat(OIDFJSON.getString(env.getObject("server").get("token_endpoint"))).isEqualTo("http://as-oidc-legacy.test.example/tenant/token");
	}

	@Test
	public void rootIssuerFallsBackToOpenidConfiguration() {
		env.putString("mcp_authorization_server_issuer", "http://as-root.test.example");
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void issuerMismatchFails() {
		env.putString("mcp_authorization_server_issuer", "http://as-wrong-issuer.test.example");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void noMetadataFails() {
		env.putString("mcp_authorization_server_issuer", "http://as-none.test.example");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
