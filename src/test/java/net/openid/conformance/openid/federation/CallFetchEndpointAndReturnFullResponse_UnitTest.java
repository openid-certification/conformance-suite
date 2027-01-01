package net.openid.conformance.openid.federation;

import com.google.gson.JsonObject;
import io.specto.hoverfly.junit.core.Hoverfly;
import io.specto.hoverfly.junit5.HoverflyExtension;
import net.openid.conformance.condition.Condition.ConditionResult;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.testmodule.Environment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static io.specto.hoverfly.junit.core.SimulationSource.dsl;
import static io.specto.hoverfly.junit.dsl.HoverflyDsl.service;
import static io.specto.hoverfly.junit.dsl.ResponseCreators.success;
import static io.specto.hoverfly.junit.dsl.matchers.HoverflyMatchers.any;

@ExtendWith(HoverflyExtension.class)
public class CallFetchEndpointAndReturnFullResponse_UnitTest {

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();
	private Environment env;

	@BeforeEach
	public void setUp(Hoverfly hoverfly) {
		hoverfly.simulate(dsl(
			service("ta.example.com")
				.get("/fetch")
				.anyQueryParams()
				.willReturn(success("eyJ.e30.sig", "application/entity-statement+jwt"))));
		hoverfly.resetJournal();
		env = new Environment();
		env.putObject("config", new JsonObject());
		env.putString("federation_endpoint_url", "http://ta.example.com/fetch");
	}

	private void appendAndFetch() {
		AppendSubToFederationEndpointUrl append = new AppendSubToFederationEndpointUrl();
		append.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		append.execute(env);
		CallFetchEndpointAndReturnFullResponse call = new CallFetchEndpointAndReturnFullResponse();
		call.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		call.execute(env);
	}

	@Test
	public void subReachesTheEndpointUnchanged(Hoverfly hoverfly) {
		env.putString("expected_sub", "https://rp.example.com/a b?x=1&y=c+d");

		appendAndFetch();

		hoverfly.verify(service("ta.example.com")
			.get("/fetch")
			.queryParam("sub", "https://rp.example.com/a b?x=1&y=c+d"));
	}

	@Test
	public void subAndTrustAnchorReachTheEndpointUnchanged(Hoverfly hoverfly) {
		env.putString("expected_sub", "https://rp.example.com/a");
		JsonObject federation = new JsonObject();
		federation.addProperty("de_trust_anchor", "https://ta.example.com/anchor?t=1");
		env.getObject("config").add("federation", federation);
		AppendAnchorToFederationEndpointUrl appendAnchor = new AppendAnchorToFederationEndpointUrl();
		appendAnchor.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		appendAnchor.execute(env);

		appendAndFetch();

		hoverfly.verify(service("ta.example.com")
			.get("/fetch")
			.queryParam("trust_anchor", "https://ta.example.com/anchor?t=1")
			.queryParam("sub", any()));
	}
}
