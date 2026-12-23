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
public class FetchMcpProtectedResourceMetadata_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private FetchMcpProtectedResourceMetadata cond;

	private static final String PRM = "{\"resource\":\"http://rs.test.example/mcp\",\"authorization_servers\":[\"http://as.test.example\"]}";

	@BeforeEach
	public void setUp(Hoverfly hoverfly) {
		hoverfly.simulate(dsl(
			service("rs.test.example")
				.get("/custom/prm.json")
				.willReturn(HoverflyDsl.response().status(200).header("Content-Type", "application/json").body(PRM))
				.get("/.well-known/oauth-protected-resource/mcp")
				.willReturn(HoverflyDsl.response().status(200).header("Content-Type", "application/json").body(PRM)),
			service("rs-root.test.example")
				.get("/.well-known/oauth-protected-resource/mcp")
				.willReturn(HoverflyDsl.response().status(404))
				.get("/.well-known/oauth-protected-resource")
				.willReturn(HoverflyDsl.response().status(200).header("Content-Type", "application/json").body(PRM)),
			service("rs-none.test.example")
				.get("/.well-known/oauth-protected-resource/mcp")
				.willReturn(HoverflyDsl.response().status(404))
				.get("/.well-known/oauth-protected-resource")
				.willReturn(HoverflyDsl.response().status(404))
				.get("/missing.json")
				.willReturn(HoverflyDsl.response().status(404))
				.get("/array.json")
				.willReturn(HoverflyDsl.response().status(200).header("Content-Type", "application/json").body("[]"))));
		hoverfly.resetJournal();

		cond = new FetchMcpProtectedResourceMetadata();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putString("mcp_endpoint_url", "http://rs.test.example/mcp");
	}

	private void challenge(String resourceMetadata) {
		JsonObject params = new JsonObject();
		if (resourceMetadata != null) {
			params.addProperty("resource_metadata", resourceMetadata);
		}
		JsonObject ch = new JsonObject();
		ch.addProperty("scheme", "Bearer");
		ch.add("params", params);
		env.putObject(ExtractMcpWwwAuthenticateChallenge.KEY, ch);
	}

	@Test
	public void advertisedUrlIsUsedFirst(Hoverfly hoverfly) {
		challenge("http://rs.test.example/custom/prm.json");
		cond.execute(env);
		assertThat(env.getString("mcp_resource_metadata_url")).isEqualTo("http://rs.test.example/custom/prm.json");
		assertThat(OIDFJSON.getString(env.getObject("oauth_protected_resource_metadata").get("resource"))).isEqualTo("http://rs.test.example/mcp");
		hoverfly.verify(service("rs.test.example").get("/.well-known/oauth-protected-resource/mcp"), io.specto.hoverfly.junit.verification.HoverflyVerifications.never());
	}

	@Test
	public void pathBasedWellKnownIsUsedWithoutChallengeParameter() {
		env.putObject(ExtractMcpWwwAuthenticateChallenge.KEY, new JsonObject());
		cond.execute(env);
		assertThat(env.getString("mcp_resource_metadata_url")).isEqualTo("http://rs.test.example/.well-known/oauth-protected-resource/mcp");
	}

	@Test
	public void rootWellKnownIsFallback() {
		env.putString("mcp_endpoint_url", "http://rs-root.test.example/mcp");
		challenge(null);
		cond.execute(env);
		assertThat(env.getString("mcp_resource_metadata_url")).isEqualTo("http://rs-root.test.example/.well-known/oauth-protected-resource");
	}

	@Test
	public void nothingFoundFails() {
		env.putString("mcp_endpoint_url", "http://rs-none.test.example/mcp");
		challenge(null);
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void advertisedUrlReturning404FailsWithoutFallback(Hoverfly hoverfly) {
		env.putString("mcp_endpoint_url", "http://rs-none.test.example/mcp");
		challenge("http://rs-none.test.example/missing.json");
		assertThrows(ConditionError.class, () -> cond.execute(env));
		hoverfly.verify(service("rs-none.test.example").get("/.well-known/oauth-protected-resource/mcp"), io.specto.hoverfly.junit.verification.HoverflyVerifications.never());
	}

	@Test
	public void nonObjectMetadataFails() {
		challenge("http://rs-none.test.example/array.json");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
