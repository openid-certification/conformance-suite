package net.openid.conformance.mcp.client;

import net.openid.conformance.testmodule.PublishTestModule;

@PublishTestModule(
	testName = "mcp-server-happy-flow",
	displayName = "MCP server: happy flow (401 challenge, discovery, authorization code + PKCE, tools/call)",
	summary = "The suite acts as an MCP client: it sends an unauthenticated request and expects a 401 with a WWW-Authenticate challenge, fetches the protected resource metadata (from the challenge URL or the well-known locations) and the authorization server metadata, runs the authorization code flow with PKCE S256 and the resource parameter, validates the iss response parameter, then uses the bearer token to call the MCP server over Streamable HTTP: server/discover (2026-07-28) or initialize (earlier revisions), tools/list and one tools/call. The client must be pre-registered at the authorization server with the redirect URI shown on the test page.",
	profile = "MCP-Authorization",
	configurationFields = {
		"mcp.server_url",
		"client.client_id"
	}
)
public class McpClientHappyFlow extends AbstractMcpClientTestModule {
}
