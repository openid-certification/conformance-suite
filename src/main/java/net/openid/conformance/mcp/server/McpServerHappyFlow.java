package net.openid.conformance.mcp.server;

import net.openid.conformance.testmodule.PublishTestModule;

@PublishTestModule(
	testName = "mcp-client-happy-flow",
	displayName = "MCP client: happy flow (discovery, authorization code + PKCE, tools/call)",
	summary = "The suite acts as an MCP server with its own authorization server: it answers the unauthenticated request with a 401 challenge, serves protected resource metadata and authorization server metadata, issues a token for the authorization code + PKCE S256 flow, then serves tools/list and one tools/call over Streamable HTTP for the pinned protocol revision. The test finishes when the MCP client under test completes a tools/call.",
	profile = "MCP-Authorization",
	configurationFields = {
		"client.client_id",
		"client.redirect_uri"
	}
)
public class McpServerHappyFlow extends AbstractMcpServerTestModule {

	@Override
	protected void onToolCallSucceeded() {
		fireTestFinished();
	}
}
