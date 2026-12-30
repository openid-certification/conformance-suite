package net.openid.conformance.mcp.client;

import com.google.common.base.Strings;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.Condition.ConditionResult;
import net.openid.conformance.condition.client.AddClientIdToRequest;
import net.openid.conformance.condition.client.AddCodeVerifierToTokenEndpointRequest;
import net.openid.conformance.condition.client.AddStateToAuthorizationEndpointRequest;
import net.openid.conformance.condition.client.BuildPlainRedirectToAuthorizationEndpoint;
import net.openid.conformance.condition.client.CallTokenEndpointAndReturnFullResponse;
import net.openid.conformance.condition.client.CheckForAccessTokenValue;
import net.openid.conformance.condition.client.CheckIfAuthorizationEndpointError;
import net.openid.conformance.condition.client.CheckIfTokenEndpointResponseError;
import net.openid.conformance.condition.client.CheckStateInAuthorizationResponse;
import net.openid.conformance.condition.client.CheckTokenEndpointHttpStatus200;
import net.openid.conformance.condition.client.CheckTokenEndpointReturnedJsonContentType;
import net.openid.conformance.condition.client.CheckTokenTypeIsBearer;
import net.openid.conformance.condition.client.CreateAuthorizationEndpointRequestFromClientInformation;
import net.openid.conformance.condition.client.CreateRandomStateValue;
import net.openid.conformance.condition.client.CreateRedirectUri;
import net.openid.conformance.condition.client.CreateTokenEndpointRequestForAuthorizationCodeGrant;
import net.openid.conformance.condition.client.EnsureServerConfigurationSupportsCodeChallengeMethodS256;
import net.openid.conformance.condition.client.ExtractAccessTokenFromTokenResponse;
import net.openid.conformance.condition.client.ExtractAuthorizationCodeFromAuthorizationResponse;
import net.openid.conformance.condition.client.ExtractJWKsFromStaticClientConfiguration;
import net.openid.conformance.condition.client.SetAuthorizationEndpointRequestResponseTypeToCode;
import net.openid.conformance.condition.common.CheckServerConfiguration;
import net.openid.conformance.mcp.condition.AddResourceToAuthorizationEndpointRequest;
import net.openid.conformance.mcp.condition.AddResourceToTokenEndpointRequest;
import net.openid.conformance.mcp.condition.BuildMcpInitializeRequest;
import net.openid.conformance.mcp.condition.BuildMcpInitializedNotification;
import net.openid.conformance.mcp.condition.BuildMcpServerDiscoverRequest;
import net.openid.conformance.mcp.condition.BuildMcpToolsCallRequest;
import net.openid.conformance.mcp.condition.BuildMcpToolsListRequest;
import net.openid.conformance.mcp.condition.CallMcpEndpoint;
import net.openid.conformance.mcp.condition.CheckMcpResponseForInsufficientScope;
import net.openid.conformance.mcp.condition.DiscoverMcpAuthorizationServerMetadata;
import net.openid.conformance.mcp.condition.EnsureMcpNotificationAccepted;
import net.openid.conformance.mcp.condition.EnsureMcpUnauthenticatedResponseIs401;
import net.openid.conformance.mcp.condition.ExtractMcpWwwAuthenticateChallenge;
import net.openid.conformance.mcp.condition.FetchMcpProtectedResourceMetadata;
import net.openid.conformance.mcp.condition.SetMcpScopeFromChallengeOrMetadata;
import net.openid.conformance.mcp.condition.SetMcpScopeFromStepUpChallenge;
import net.openid.conformance.mcp.condition.ValidateMcpAuthorizationResponseIss;
import net.openid.conformance.mcp.condition.ValidateMcpInitializeResult;
import net.openid.conformance.mcp.condition.ValidateMcpJsonRpcResponse;
import net.openid.conformance.mcp.condition.ValidateMcpProtectedResourceMetadata;
import net.openid.conformance.mcp.condition.ValidateMcpServerDiscoverResult;
import net.openid.conformance.mcp.condition.ValidateMcpToolsCallResult;
import net.openid.conformance.mcp.condition.ValidateMcpToolsListResult;
import net.openid.conformance.mcp.variant.McpProtocolRevision;
import net.openid.conformance.sequence.client.CreateJWTClientAuthenticationAssertionWithIssAudAndAddToTokenEndpointRequest;
import net.openid.conformance.sequence.client.SetupPkceAndAddToAuthorizationRequest;
import net.openid.conformance.testmodule.AbstractRedirectServerTestModule;
import net.openid.conformance.testmodule.TestFailureException;
import net.openid.conformance.util.OAuthUriUtil;
import net.openid.conformance.variant.ClientAuthType;
import net.openid.conformance.variant.VariantConfigurationFields;
import net.openid.conformance.variant.VariantNotApplicable;
import net.openid.conformance.variant.VariantParameters;

/**
 * The suite acting as an MCP client against an MCP server (and its authorization server) under
 * test: unauthenticated probe → 401 challenge → protected resource metadata → authorization
 * server metadata → authorization code + PKCE S256 with `resource` → token → MCP requests over
 * Streamable HTTP for the pinned protocol revision. If tools/call draws a 403 insufficient_scope
 * challenge, the suite steps up (re-authorizes with the challenged scope) once and retries it.
 *
 * The client is pre-registered at the authorization server; `client.client_id` (and `client.jwks`
 * for private_key_jwt) come from the test configuration. The redirect URI the suite uses is shown
 * on the test page and must be registered.
 */
@VariantParameters({
	McpProtocolRevision.class,
	ClientAuthType.class
})
@VariantNotApplicable(parameter = ClientAuthType.class, values = {
	"client_secret_basic", "client_secret_post", "client_secret_jwt", "mtls", "client_attestation"
})
@VariantConfigurationFields(parameter = ClientAuthType.class, value = "private_key_jwt", configurationFields = {
	"client.jwks"
})
public abstract class AbstractMcpClientTestModule extends AbstractRedirectServerTestModule {

	/** Set once tools/call has drawn an insufficient_scope challenge and a second authorization is under way. */
	private boolean stepUpInProgress = false;

	@Override
	public void configure(JsonObject config, String baseUrl, String externalUrlOverride, String baseMtlsUrl) {
		env.putObject("config", config);
		env.putString("base_url", baseUrl);

		env.putObject("client", copyConfigSection(config, "client", "Client"));
		String mcpServerUrl = env.getString("config", "mcp.server_url");
		if (Strings.isNullOrEmpty(mcpServerUrl)) {
			throw new TestFailureException(getId(), "The MCP server URL (mcp.server_url) is missing from the test configuration");
		}
		env.putString("mcp_endpoint_url", OAuthUriUtil.stripTrailingSlash(mcpServerUrl));
		env.putString("mcp_protocol_version", getVariant(McpProtocolRevision.class).version());

		callAndStopOnFailure(CreateRedirectUri.class);
		if (getVariant(ClientAuthType.class) == ClientAuthType.PRIVATE_KEY_JWT) {
			callAndStopOnFailure(ExtractJWKsFromStaticClientConfiguration.class);
		}

		exposeEnvString("redirect_uri");
		exposeEnvString("mcp_endpoint_url");

		setStatus(Status.CONFIGURED);
		fireSetupDone();
	}

	private JsonObject copyConfigSection(JsonObject config, String key, String uiSection) {
		JsonElement section = config.get(key);
		if (section == null || !section.isJsonObject()) {
			throw new TestFailureException(getId(), "The '" + uiSection + "' section is missing from the test configuration");
		}
		return section.getAsJsonObject().deepCopy();
	}

	protected boolean isModern() {
		return getVariant(McpProtocolRevision.class).isModern();
	}

	@Override
	public void start() {
		setStatus(Status.RUNNING);

		eventLog.startBlock("Unauthenticated request to the MCP server");
		env.putBoolean("mcp_send_access_token", false);
		buildFirstRequest();
		callAndStopOnFailure(CallMcpEndpoint.class, "MCP-HTTP-sending-messages");
		callAndStopOnFailure(EnsureMcpUnauthenticatedResponseIs401.class, "MCP-AUTHZ-token-handling");
		callAndStopOnFailure(ExtractMcpWwwAuthenticateChallenge.class, "MCP-DISCOVERY-protected-resource-metadata-discovery-requirements", "RFC9728-5.1");
		eventLog.endBlock();

		eventLog.startBlock("Discovery");
		callAndStopOnFailure(FetchMcpProtectedResourceMetadata.class, "MCP-DISCOVERY-protected-resource-metadata-discovery-requirements", "RFC9728-3");
		callAndStopOnFailure(ValidateMcpProtectedResourceMetadata.class, "MCP-DISCOVERY-authorization-server-location", "RFC9728-3.3");
		callAndStopOnFailure(DiscoverMcpAuthorizationServerMetadata.class, "MCP-DISCOVERY-authorization-server-metadata-discovery", "RFC8414-3.3");
		callAndStopOnFailure(CheckServerConfiguration.class);
		callAndStopOnFailure(EnsureServerConfigurationSupportsCodeChallengeMethodS256.class, "MCP-AUTHZ-SEC-authorization-code-protection");
		eventLog.endBlock();

		eventLog.startBlock("Authorization request");
		callAndStopOnFailure(CreateRandomStateValue.class);
		callAndStopOnFailure(CreateAuthorizationEndpointRequestFromClientInformation.class);
		callAndStopOnFailure(SetMcpScopeFromChallengeOrMetadata.class, "MCP-AUTHZ-scope-selection-strategy");
		finishAuthorizationRequestAndRedirect();
		eventLog.endBlock();
	}

	/** State, response_type, PKCE, resource, then the redirect; shared by the first and step-up rounds. */
	private void finishAuthorizationRequestAndRedirect() {
		callAndStopOnFailure(AddStateToAuthorizationEndpointRequest.class);
		callAndStopOnFailure(SetAuthorizationEndpointRequestResponseTypeToCode.class);
		call(sequence(SetupPkceAndAddToAuthorizationRequest.class));
		callAndStopOnFailure(AddResourceToAuthorizationEndpointRequest.class, "MCP-AUTHZ-resource-parameter-implementation", "RFC8707-2.1");
		callAndStopOnFailure(BuildPlainRedirectToAuthorizationEndpoint.class);
		performRedirect();
	}

	/**
	 * The unauthenticated probe. Modern revisions send a `server/discover` (MCP-VERS); legacy
	 * revisions an `initialize`, as that is the first message such a client would send.
	 */
	private void buildFirstRequest() {
		if (isModern()) {
			callAndStopOnFailure(BuildMcpServerDiscoverRequest.class);
		} else {
			callAndStopOnFailure(BuildMcpInitializeRequest.class);
		}
	}

	@Override
	protected void processCallback() {
		env.mapKey("authorization_endpoint_response", "callback_query_params");
		callAndContinueOnFailure(ValidateMcpAuthorizationResponseIss.class, ConditionResult.FAILURE, "MCP-AUTHZ-authorization-response-validation", "OAuth2-iss-2.4");
		callAndStopOnFailure(CheckIfAuthorizationEndpointError.class);
		callAndStopOnFailure(CheckStateInAuthorizationResponse.class);
		callAndStopOnFailure(ExtractAuthorizationCodeFromAuthorizationResponse.class);

		exchangeCodeForToken();
		env.putBoolean("mcp_send_access_token", true);

		if (stepUpInProgress) {
			// MCP-AUTHZ-step-up-authorization-flow step 4: retry the original request with the new token
			eventLog.startBlock("MCP tools/call (retry with stepped-up token)");
			callToolAndValidate();
			eventLog.endBlock();
			fireTestFinished();
			return;
		}

		if (isModern()) {
			modernMcpFlow();
		} else {
			legacyMcpFlow();
		}
		if (stepUpInProgress) {
			// tools/call drew an insufficient_scope challenge; the step-up redirect has been issued and
			// the test is waiting for the second callback, which will finish it
			return;
		}
		fireTestFinished();
	}

	private void exchangeCodeForToken() {
		eventLog.startBlock("Token endpoint");
		callAndStopOnFailure(CreateTokenEndpointRequestForAuthorizationCodeGrant.class);
		callAndStopOnFailure(AddCodeVerifierToTokenEndpointRequest.class, "RFC7636-4.5");
		callAndStopOnFailure(AddResourceToTokenEndpointRequest.class, "MCP-AUTHZ-resource-parameter-implementation", "RFC8707-2.2");
		mapClientAuthKeys("token_endpoint_request_form_parameters", "token_endpoint_request_headers");
		if (getVariant(ClientAuthType.class) == ClientAuthType.PRIVATE_KEY_JWT) {
			call(sequence(CreateJWTClientAuthenticationAssertionWithIssAudAndAddToTokenEndpointRequest.class));
		} else {
			callAndStopOnFailure(AddClientIdToRequest.class, "RFC6749-4.1.3");
		}
		unmapClientAuthKeys();
		callAndStopOnFailure(CallTokenEndpointAndReturnFullResponse.class);
		callAndStopOnFailure(CheckIfTokenEndpointResponseError.class);
		callAndStopOnFailure(CheckTokenEndpointHttpStatus200.class);
		callAndContinueOnFailure(CheckTokenEndpointReturnedJsonContentType.class, ConditionResult.FAILURE);
		callAndStopOnFailure(CheckForAccessTokenValue.class);
		callAndContinueOnFailure(CheckTokenTypeIsBearer.class, ConditionResult.FAILURE, "MCP-AUTHZ-token-requirements");
		callAndStopOnFailure(ExtractAccessTokenFromTokenResponse.class);
		eventLog.endBlock();
	}

	/**
	 * 2026-07-28: stateless, per-request `_meta`; `server/discover` then tools.
	 */
	protected void modernMcpFlow() {
		eventLog.startBlock("MCP server/discover");
		callAndStopOnFailure(BuildMcpServerDiscoverRequest.class, "MCP-BASIC-_meta");
		callAndStopOnFailure(CallMcpEndpoint.class, "MCP-HTTP-sending-messages", "MCP-HTTP-standard-request-headers");
		callAndStopOnFailure(ValidateMcpJsonRpcResponse.class, "MCP-BASIC-responses");
		callAndStopOnFailure(ValidateMcpServerDiscoverResult.class, "MCP-VERS-protocol-version-negotiation");
		eventLog.endBlock();

		toolsFlow();
	}

	/**
	 * ≤ 2025-11-25: `initialize` / `notifications/initialized` lifecycle, then tools.
	 */
	protected void legacyMcpFlow() {
		eventLog.startBlock("MCP initialize");
		callAndStopOnFailure(BuildMcpInitializeRequest.class, "MCP-LEGACY-LIFECYCLE-initialization");
		callAndStopOnFailure(CallMcpEndpoint.class, "MCP-LEGACY-HTTP-sending-messages-to-the-server");
		callAndStopOnFailure(ValidateMcpJsonRpcResponse.class, "MCP-BASIC-responses");
		callAndStopOnFailure(ValidateMcpInitializeResult.class, "MCP-LEGACY-LIFECYCLE-initialization");
		callAndStopOnFailure(BuildMcpInitializedNotification.class, "MCP-LEGACY-LIFECYCLE-initialization");
		callAndStopOnFailure(CallMcpEndpoint.class, "MCP-LEGACY-HTTP-protocol-version-header");
		callAndContinueOnFailure(EnsureMcpNotificationAccepted.class, ConditionResult.FAILURE, "MCP-LEGACY-HTTP-sending-messages-to-the-server");
		eventLog.endBlock();

		toolsFlow();
	}

	private void toolsFlow() {
		eventLog.startBlock("MCP tools/list");
		callAndStopOnFailure(BuildMcpToolsListRequest.class);
		callAndStopOnFailure(CallMcpEndpoint.class, "MCP-AUTHZ-token-requirements");
		callAndStopOnFailure(ValidateMcpJsonRpcResponse.class, "MCP-BASIC-responses");
		callAndStopOnFailure(ValidateMcpToolsListResult.class, "MCP-TOOLS-listing-tools");
		eventLog.endBlock();

		eventLog.startBlock("MCP tools/call");
		callAndStopOnFailure(BuildMcpToolsCallRequest.class);
		callAndStopOnFailure(CallMcpEndpoint.class, "MCP-HTTP-standard-request-headers");
		callAndStopOnFailure(CheckMcpResponseForInsufficientScope.class, "MCP-AUTHZ-runtime-insufficient-scope-errors");
		if (Boolean.TRUE.equals(env.getBoolean(CheckMcpResponseForInsufficientScope.FLAG))) {
			eventLog.endBlock();
			stepUpAuthorization();
			return;
		}
		validateToolsCallResponse();
		eventLog.endBlock();
	}

	/**
	 * MCP-AUTHZ-step-up-authorization-flow: the token the first authorization produced does not
	 * cover tools/call, so re-authorize with the scope the 403 challenge named and (in
	 * processCallback) retry the call. One step-up only: the specification says to retry "no more
	 * than a few times", and a second insufficient_scope for the same operation after the server
	 * has been given exactly the scope it asked for is a server defect, not something to work
	 * around.
	 */
	private void stepUpAuthorization() {
		stepUpInProgress = true;
		eventLog.startBlock("Step-up authorization request");
		callAndStopOnFailure(CreateRandomStateValue.class);
		callAndStopOnFailure(CreateAuthorizationEndpointRequestFromClientInformation.class);
		callAndStopOnFailure(SetMcpScopeFromStepUpChallenge.class, "MCP-AUTHZ-step-up-authorization-flow", "MCP-AUTHZ-scope-selection-strategy");
		finishAuthorizationRequestAndRedirect();
		eventLog.endBlock();
	}

	/** The retried tools/call after step-up; a second insufficient_scope here is a failure. */
	private void callToolAndValidate() {
		callAndStopOnFailure(BuildMcpToolsCallRequest.class);
		callAndStopOnFailure(CallMcpEndpoint.class, "MCP-HTTP-standard-request-headers");
		callAndStopOnFailure(CheckMcpResponseForInsufficientScope.class, "MCP-AUTHZ-runtime-insufficient-scope-errors");
		if (Boolean.TRUE.equals(env.getBoolean(CheckMcpResponseForInsufficientScope.FLAG))) {
			throw new TestFailureException(getId(), "The MCP server answered insufficient_scope again after the client obtained a token with exactly the scope the first challenge asked for ("
				+ env.getString("mcp_requested_scope") + "); the server's challenge does not name the scopes the operation needs (MCP-AUTHZ-runtime-insufficient-scope-errors)");
		}
		validateToolsCallResponse();
	}

	private void validateToolsCallResponse() {
		callAndStopOnFailure(ValidateMcpJsonRpcResponse.class, "MCP-BASIC-responses");
		callAndContinueOnFailure(ValidateMcpToolsCallResult.class, ConditionResult.FAILURE, "MCP-TOOLS-calling-tools");
	}
}
