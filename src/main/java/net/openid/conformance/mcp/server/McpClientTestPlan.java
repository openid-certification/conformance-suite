package net.openid.conformance.mcp.server;

import net.openid.conformance.plan.PublishTestPlan;
import net.openid.conformance.plan.TestPlan;

/**
 * Tests for an MCP client implementation; the suite plays the MCP server and authorization server.
 */
@PublishTestPlan(
	testPlanName = "mcp-client-test-plan",
	shortName = "MCP client",
	certifiable = false,
	alpha = true,
	displayName = "MCP client test plan (alpha, not part of a certification program)",
	summary = "Exercises an MCP client implementation against the suite acting as an MCP server and authorization server: protected resource metadata discovery, authorization server metadata discovery, authorization code with PKCE S256, resource indicators, bearer token use and the Streamable HTTP transport. Transport and lifecycle follow the selected protocol revision; authorization is always checked against the 2026-07-28 authorization specification.",
	profile = TestPlan.ProfileNames.mcpClientTest,
	specFamily = TestPlan.SpecFamilyNames.mcp,
	testModules = {
		McpServerHappyFlow.class
	}
)
public class McpClientTestPlan implements TestPlan {
}
