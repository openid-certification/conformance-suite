package net.openid.conformance.mcp.client;

import net.openid.conformance.plan.PublishTestPlan;
import net.openid.conformance.plan.TestPlan;

/**
 * Tests for an MCP server implementation (and the authorization server it names); the suite plays
 * the MCP client.
 */
@PublishTestPlan(
	testPlanName = "mcp-server-test-plan",
	shortName = "MCP server",
	certifiable = false,
	alpha = true,
	displayName = "MCP server test plan (alpha, not part of a certification program)",
	summary = "Exercises an MCP server implementation and its authorization server with the suite acting as an MCP client: 401 challenge, protected resource metadata, authorization server metadata, authorization code with PKCE S256, resource indicators, iss validation, bearer token use and the Streamable HTTP transport. Transport and lifecycle follow the selected protocol revision; authorization is always checked against the 2026-07-28 authorization specification.",
	profile = TestPlan.ProfileNames.mcpServerTest,
	specFamily = TestPlan.SpecFamilyNames.mcp,
	testModules = {
		McpClientHappyFlow.class
	}
)
public class McpServerTestPlan implements TestPlan {
}
