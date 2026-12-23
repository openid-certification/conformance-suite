package net.openid.conformance.mcp.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import net.openid.conformance.condition.Condition.ConditionResult;
import net.openid.conformance.condition.as.AddCodeToAuthorizationEndpointResponseParams;
import net.openid.conformance.condition.as.AddIssToAuthorizationEndpointResponseParams;
import net.openid.conformance.condition.as.CheckForClientAssertionJtiReuse;
import net.openid.conformance.condition.as.CheckPkceCodeVerifier;
import net.openid.conformance.condition.as.CreateAuthorizationCode;
import net.openid.conformance.condition.as.CreateAuthorizationEndpointResponseParams;
import net.openid.conformance.condition.as.CreateEffectiveAuthorizationRequestParameters;
import net.openid.conformance.condition.as.CreateRefreshToken;
import net.openid.conformance.condition.as.CreateTokenEndpointResponse;
import net.openid.conformance.condition.as.EnsureClientAssertionTypeIsJwt;
import net.openid.conformance.condition.as.EnsureClientIdIsPresentOnTokenRequest;
import net.openid.conformance.condition.as.EnsureMatchingClientId;
import net.openid.conformance.condition.as.EnsureResponseTypeIsCode;
import net.openid.conformance.condition.as.EnsureValidRedirectUriForAuthorizationEndpointRequest;
import net.openid.conformance.condition.as.ExtractClientAssertion;
import net.openid.conformance.condition.as.GenerateBearerAccessToken;
import net.openid.conformance.condition.as.SendAuthorizationResponseWithResponseModeQuery;
import net.openid.conformance.condition.as.ValidateAuthorizationCode;
import net.openid.conformance.condition.as.ValidateClientAssertionAudClaimIsIssuerAsString;
import net.openid.conformance.condition.as.ValidateClientAssertionClaims;
import net.openid.conformance.condition.as.ValidateClientAssertionSignature;
import net.openid.conformance.condition.as.ValidateRedirectUriForTokenEndpointRequest;
import net.openid.conformance.mcp.JsonRpc;
import net.openid.conformance.mcp.McpConstants;
import net.openid.conformance.mcp.condition.AbstractMcpRequestCheck;
import net.openid.conformance.mcp.condition.EnsureMcpAuthorizationRequestContainsResource;
import net.openid.conformance.mcp.condition.EnsureMcpAuthorizationRequestContainsS256CodeChallenge;
import net.openid.conformance.mcp.condition.EnsureMcpLegacyProtocolVersionHeader;
import net.openid.conformance.mcp.condition.EnsureMcpRequestAcceptsJsonAndSse;
import net.openid.conformance.mcp.condition.EnsureMcpRequestHasRequiredMeta;
import net.openid.conformance.mcp.condition.EnsureMcpRequestHeadersMatchBody;
import net.openid.conformance.mcp.condition.EnsureMcpRequestOriginIsValid;
import net.openid.conformance.mcp.condition.EnsureMcpRequestProtocolVersionIsSupported;
import net.openid.conformance.mcp.condition.EnsureMcpTokenRequestContainsResource;
import net.openid.conformance.mcp.condition.ExtractMcpClientRegistrationFromConfig;
import net.openid.conformance.mcp.condition.ExtractMcpJsonRpcMessage;
import net.openid.conformance.mcp.condition.GenerateMcpServerDocuments;
import net.openid.conformance.mcp.condition.ValidateMcpBearerAccessToken;
import net.openid.conformance.mcp.variant.McpProtocolRevision;
import net.openid.conformance.mcp.variant.McpResourceMetadataLocation;
import net.openid.conformance.testmodule.AbstractTestModule;
import net.openid.conformance.testmodule.OIDFJSON;
import net.openid.conformance.util.OAuthUriUtil;
import net.openid.conformance.variant.ClientAuthType;
import net.openid.conformance.variant.VariantConfigurationFields;
import net.openid.conformance.variant.VariantNotApplicable;
import net.openid.conformance.variant.VariantParameters;
import org.apache.commons.lang3.RandomStringUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.view.RedirectView;

import java.net.URI;

/**
 * The suite acting as an MCP server (Streamable HTTP, JSON-RPC 2.0) with its own authorization
 * server against an MCP client under test.
 *
 * Endpoints (all under the test's base URL, so any alias works and several tests can run side by side):
 * - `mcp` - the MCP endpoint; requires a bearer token issued by the `token` endpoint
 * - `/.well-known/oauth-protected-resource/test/a/{alias}/mcp` or `resource-metadata.json` - RFC 9728 metadata
 * - `/.well-known/oauth-authorization-server/test/a/{alias}/as`, `/.well-known/openid-configuration/test/a/{alias}/as` - RFC 8414 metadata
 * - `authorize`, `token`, `jwks` - the authorization server
 *
 * Every MCP protocol check records the HTTP status / JSON-RPC error the specification requires in
 * `mcp_request_error`; the module answers with it whether or not the check is configured to fail
 * the test, so a non-conforming client still sees spec-correct behaviour.
 */
@VariantParameters({
	McpProtocolRevision.class,
	McpResourceMetadataLocation.class,
	ClientAuthType.class
})
@VariantNotApplicable(parameter = ClientAuthType.class, values = {
	"client_secret_basic", "client_secret_post", "client_secret_jwt", "mtls", "client_attestation"
})
@VariantConfigurationFields(parameter = ClientAuthType.class, value = "private_key_jwt", configurationFields = {
	"client.jwks"
})
public abstract class AbstractMcpServerTestModule extends AbstractTestModule {

	private static final String TOOL_DESCRIPTION = "Echoes the text argument back (conformance suite test tool)";

	@Override
	public void configure(JsonObject config, String baseUrl, String externalUrlOverride, String baseMtlsUrl) {
		env.putObject("config", config);
		env.putString("base_url", baseUrl);

		McpProtocolRevision revision = getVariant(McpProtocolRevision.class);
		env.putString("mcp_protocol_version", revision.version());
		env.putString("mcp_supported_protocol_versions", revision.version());
		env.putString("mcp_resource_metadata_location", getVariant(McpResourceMetadataLocation.class).toString());

		callAndStopOnFailure(McpServerGenerateJWKs.class);
		callAndStopOnFailure(GenerateMcpServerDocuments.class);
		callAndStopOnFailure(ExtractMcpClientRegistrationFromConfig.class, "MCP-AUTHZ-SEC-open-redirection");

		exposeEnvString("issuer");
		exposeEnvString("mcp_endpoint_url");
		exposeEnvString("resource_metadata_url");

		setStatus(Status.CONFIGURED);
		fireSetupDone();
	}

	@Override
	public void start() {
		setStatus(Status.WAITING);
		eventLog.log(getName(), args("msg", "Point the MCP client under test at the MCP endpoint and let it complete authorization, then call a tool",
			"mcp_endpoint_url", env.getString("mcp_endpoint_url"),
			"protocol_revision", env.getString("mcp_protocol_version")));
	}

	protected boolean isModern() {
		return getVariant(McpProtocolRevision.class).isModern();
	}

	private HttpHeaders jsonHeaders() {
		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.APPLICATION_JSON);
		return headers;
	}

	private String storeIncomingRequest(JsonObject requestParts) {
		String requestId = "incoming_request_" + RandomStringUtils.secure().nextAlphanumeric(37);
		env.putObject(requestId, requestParts);
		return requestId;
	}

	private String wellKnownPath(String issuerOrResource, String type) {
		return URI.create(OAuthUriUtil.generateWellKnownUrlForPath(issuerOrResource, type)).getRawPath();
	}

	@Override
	public Object handleWellKnown(String path, HttpServletRequest req, HttpServletResponse res, HttpSession session, JsonObject requestParts) {
		String issuer = env.getString("issuer");
		String document;
		String title;
		if (getVariant(McpResourceMetadataLocation.class) == McpResourceMetadataLocation.WELL_KNOWN
			&& wellKnownPath(env.getString("mcp_endpoint_url"), "oauth-protected-resource").equals(path)) {
			document = GenerateMcpServerDocuments.PRM_KEY;
			title = "Serve protected resource metadata";
		} else if (wellKnownPath(issuer, "oauth-authorization-server").equals(path)
			|| wellKnownPath(issuer, "openid-configuration").equals(path)) {
			document = "server";
			title = "Serve authorization server metadata";
		} else {
			return super.handleWellKnown(path, req, res, session, requestParts);
		}

		setStatus(Status.RUNNING);
		String requestId = storeIncomingRequest(requestParts);
		call(exec().startBlock(title).mapKey("incoming_request", requestId));
		JsonObject body = env.getObject(document);
		call(exec().unmapKey("incoming_request").endBlock());
		setStatus(Status.WAITING);
		return new ResponseEntity<Object>(body, jsonHeaders(), HttpStatus.OK);
	}

	@Override
	public Object handleHttp(String path, HttpServletRequest req, HttpServletResponse res, HttpSession session, JsonObject requestParts) {
		switch (path) {
			case GenerateMcpServerDocuments.MCP_ENDPOINT_PATH:
				return mcpEndpoint(storeIncomingRequest(requestParts));
			case "authorize":
				return authorizationEndpoint(storeIncomingRequest(requestParts));
			case "token":
				return tokenEndpoint(storeIncomingRequest(requestParts));
			case "jwks":
				return serveDocument(storeIncomingRequest(requestParts), "Serve JWKS", "server_public_jwks");
			case GenerateMcpServerDocuments.ISSUER_PATH_SEGMENT + "/.well-known/openid-configuration":
				// the path-appended OIDC discovery URL, the third candidate in the MCP discovery order
				// (MCP-DISCOVERY-authorization-server-metadata-discovery); it has the alias before
				// /.well-known/ so TestDispatcher delivers it here rather than to handleWellKnown
				return serveDocument(storeIncomingRequest(requestParts), "Serve authorization server metadata", "server");
			case GenerateMcpServerDocuments.PRM_ALTERNATE_PATH:
				if (getVariant(McpResourceMetadataLocation.class) == McpResourceMetadataLocation.RESOURCE_METADATA_ONLY) {
					return serveDocument(storeIncomingRequest(requestParts), "Serve protected resource metadata (non well-known location)", GenerateMcpServerDocuments.PRM_KEY);
				}
				return super.handleHttp(path, req, res, session, requestParts);
			default:
				return super.handleHttp(path, req, res, session, requestParts);
		}
	}

	private Object serveDocument(String requestId, String title, String document) {
		setStatus(Status.RUNNING);
		call(exec().startBlock(title).mapKey("incoming_request", requestId));
		JsonObject body = env.getObject(document);
		call(exec().unmapKey("incoming_request").endBlock());
		setStatus(Status.WAITING);
		return new ResponseEntity<Object>(body, jsonHeaders(), HttpStatus.OK);
	}

	// ---- authorization server -------------------------------------------------------------

	protected Object authorizationEndpoint(String requestId) {
		setStatus(Status.RUNNING);
		call(exec().startBlock("Authorization endpoint").mapKey("incoming_request", requestId));

		env.putObject("authorization_endpoint_http_request_params", env.getObject(requestId).getAsJsonObject("query_string_params"));
		callAndStopOnFailure(CreateEffectiveAuthorizationRequestParameters.class);

		callAndStopOnFailure(EnsureMatchingClientId.class, "RFC6749-4.1.1");
		callAndStopOnFailure(EnsureValidRedirectUriForAuthorizationEndpointRequest.class, "MCP-AUTHZ-SEC-open-redirection");
		callAndStopOnFailure(EnsureResponseTypeIsCode.class, "RFC6749-4.1.1");
		callAndContinueOnFailure(EnsureMcpAuthorizationRequestContainsS256CodeChallenge.class, ConditionResult.FAILURE, "MCP-AUTHZ-SEC-authorization-code-protection", "RFC7636-4.2");
		callAndContinueOnFailure(EnsureMcpAuthorizationRequestContainsResource.class, ConditionResult.FAILURE, "MCP-AUTHZ-resource-parameter-implementation");

		callAndStopOnFailure(CreateAuthorizationCode.class);
		callAndStopOnFailure(CreateAuthorizationEndpointResponseParams.class);
		callAndStopOnFailure(AddCodeToAuthorizationEndpointResponseParams.class);
		callAndStopOnFailure(AddIssToAuthorizationEndpointResponseParams.class, "OAuth2-iss-2", "MCP-AUTHZ-authorization-response-validation");
		callAndStopOnFailure(SendAuthorizationResponseWithResponseModeQuery.class);

		String redirectTo = env.getString("authorization_endpoint_response_redirect");

		call(exec().unmapKey("incoming_request").endBlock());
		setStatus(Status.WAITING);
		return new RedirectView(redirectTo, false, false, false);
	}

	protected Object tokenEndpoint(String requestId) {
		setStatus(Status.RUNNING);
		call(exec().startBlock("Token endpoint").mapKey("token_endpoint_request", requestId));

		if (getVariant(ClientAuthType.class) == ClientAuthType.PRIVATE_KEY_JWT) {
			callAndStopOnFailure(ExtractClientAssertion.class, "RFC7523-2.2");
			callAndStopOnFailure(EnsureClientAssertionTypeIsJwt.class, "RFC7523-2.2");
			callAndStopOnFailure(ValidateClientAssertionSignature.class, "RFC7523-3");
			callAndStopOnFailure(ValidateClientAssertionClaims.class, "RFC7523-3");
			callAndStopOnFailure(ValidateClientAssertionAudClaimIsIssuerAsString.class, "RFC7523-3");
			callAndContinueOnFailure(CheckForClientAssertionJtiReuse.class, ConditionResult.WARNING, "RFC7523-3");
		} else {
			callAndStopOnFailure(EnsureClientIdIsPresentOnTokenRequest.class, "RFC6749-3.2.1");
		}
		callAndStopOnFailure(ValidateAuthorizationCode.class, "RFC6749-4.1.3");
		callAndStopOnFailure(ValidateRedirectUriForTokenEndpointRequest.class, "RFC6749-4.1.3");
		callAndContinueOnFailure(EnsureMcpTokenRequestContainsResource.class, ConditionResult.FAILURE, "MCP-AUTHZ-resource-parameter-implementation");
		call(sequence(CheckPkceCodeVerifier.class));

		callAndStopOnFailure(GenerateBearerAccessToken.class);
		callAndStopOnFailure(CreateRefreshToken.class);
		env.putString("access_token_expiration", "3600");
		String scope = env.getString(CreateEffectiveAuthorizationRequestParameters.ENV_KEY, CreateEffectiveAuthorizationRequestParameters.SCOPE);
		if (scope != null) {
			env.putString("scope", scope);
		}
		callAndStopOnFailure(CreateTokenEndpointResponse.class);
		JsonObject response = env.getObject("token_endpoint_response");

		call(exec().unmapKey("token_endpoint_request").endBlock());
		setStatus(Status.WAITING);

		HttpHeaders headers = jsonHeaders();
		headers.setCacheControl("no-store");
		return new ResponseEntity<Object>(response, headers, HttpStatus.OK);
	}

	// ---- MCP endpoint ---------------------------------------------------------------------

	protected Object mcpEndpoint(String requestId) {
		setStatus(Status.RUNNING);
		call(exec().startBlock("MCP endpoint").mapKey("incoming_request", requestId));
		env.removeObject(AbstractMcpRequestCheck.ERROR_KEY);
		env.removeObject("mcp_request");
		env.removeNativeValue("mcp_request_method");
		env.removeNativeValue("mcp_request_protocol_version");
		env.removeNativeValue("mcp_token_outcome");

		try {
			return handleMcpRequest(requestId);
		} finally {
			call(exec().unmapKey("incoming_request").endBlock());
			if (getStatus() == Status.RUNNING) {
				setStatus(Status.WAITING);
			}
		}
	}

	private Object handleMcpRequest(String requestId) {
		String method = env.getString(requestId, "method");

		// MCP-HTTP-security-endpoint: Origin validation applies to every request
		callAndContinueOnFailure(EnsureMcpRequestOriginIsValid.class, ConditionResult.FAILURE, "MCP-HTTP-security-endpoint");
		if (env.containsObject(AbstractMcpRequestCheck.ERROR_KEY)) {
			return errorResponse(null);
		}

		if (!"POST".equalsIgnoreCase(method)) {
			if (isModern()) {
				// MCP-HTTP-backward-compatibility: a server implementing only this revision answers GET/DELETE with 405
				return new ResponseEntity<Object>(null, new HttpHeaders(), HttpStatus.METHOD_NOT_ALLOWED);
			}
			// MCP-LEGACY-HTTP-listening-for-messages-from-the-server: a server that does not offer an SSE stream
			// returns 405; MCP-LEGACY-HTTP-session-management: DELETE MAY be answered with 405
			return new ResponseEntity<Object>(null, new HttpHeaders(), HttpStatus.METHOD_NOT_ALLOWED);
		}

		callAndContinueOnFailure(ValidateMcpBearerAccessToken.class, ConditionResult.FAILURE, "MCP-AUTHZ-token-requirements", "MCP-AUTHZ-token-handling");
		if (!"valid".equals(env.getString("mcp_token_outcome"))) {
			return unauthorizedResponse();
		}

		callAndContinueOnFailure(EnsureMcpRequestAcceptsJsonAndSse.class, ConditionResult.FAILURE, "MCP-HTTP-sending-messages");
		if (env.containsObject(AbstractMcpRequestCheck.ERROR_KEY)) {
			return errorResponse(null);
		}

		callAndContinueOnFailure(ExtractMcpJsonRpcMessage.class, ConditionResult.FAILURE, "MCP-HTTP-sending-messages", "MCP-BASIC-messages");
		if (env.containsObject(AbstractMcpRequestCheck.ERROR_KEY)) {
			return errorResponse(null);
		}
		JsonObject message = env.getObject("mcp_request");
		JsonElement id = message.get("id");
		String rpcMethod = env.getString("mcp_request_method");

		if (isModern()) {
			return handleModernRequest(message, id, rpcMethod);
		}
		return handleLegacyRequest(message, id, rpcMethod);
	}

	private Object handleModernRequest(JsonObject message, JsonElement id, String rpcMethod) {
		callAndContinueOnFailure(EnsureMcpRequestHeadersMatchBody.class, ConditionResult.FAILURE,
			"MCP-HTTP-protocol-version-header", "MCP-HTTP-standard-request-headers", "MCP-HTTP-server-validation");
		if (env.containsObject(AbstractMcpRequestCheck.ERROR_KEY)) {
			return errorResponse(id);
		}
		if (JsonRpc.isNotification(message)) {
			// MCP-HTTP-sending-messages: notifications are accepted with 202 and no body
			return new ResponseEntity<Object>(null, new HttpHeaders(), HttpStatus.ACCEPTED);
		}
		callAndContinueOnFailure(EnsureMcpRequestHasRequiredMeta.class, ConditionResult.FAILURE, "MCP-BASIC-_meta");
		if (env.containsObject(AbstractMcpRequestCheck.ERROR_KEY)) {
			return errorResponse(id);
		}
		callAndContinueOnFailure(EnsureMcpRequestProtocolVersionIsSupported.class, ConditionResult.FAILURE, "MCP-VERS-protocol-version-negotiation");
		if (env.containsObject(AbstractMcpRequestCheck.ERROR_KEY)) {
			return errorResponse(id);
		}

		JsonObject params = JsonRpc.getParams(message);
		switch (rpcMethod) {
			case McpConstants.METHOD_SERVER_DISCOVER:
				return resultResponse(id, withServerInfo(discoverResult()));
			case McpConstants.METHOD_TOOLS_LIST:
				return resultResponse(id, withServerInfo(toolsListResult()));
			case McpConstants.METHOD_TOOLS_CALL:
				return toolsCall(id, params, true);
			case McpConstants.METHOD_PING:
				return resultResponse(id, withServerInfo(completeResult()));
			default:
				// MCP-HTTP-protocol-version-header: unknown method → 404 with -32601
				return jsonRpcError(id, HttpStatus.NOT_FOUND, McpConstants.ERROR_METHOD_NOT_FOUND, "Method not found", null);
		}
	}

	private Object handleLegacyRequest(JsonObject message, JsonElement id, String rpcMethod) {
		callAndContinueOnFailure(EnsureMcpLegacyProtocolVersionHeader.class, ConditionResult.FAILURE, "MCP-LEGACY-HTTP-protocol-version-header");
		if (env.containsObject(AbstractMcpRequestCheck.ERROR_KEY)) {
			return errorResponse(id);
		}
		if (JsonRpc.isNotification(message)) {
			if (McpConstants.METHOD_INITIALIZED.equals(rpcMethod)) {
				env.putBoolean("mcp_legacy_initialized", true);
			}
			// MCP-LEGACY-HTTP-sending-messages-to-the-server: 202 Accepted with no body
			return new ResponseEntity<Object>(null, new HttpHeaders(), HttpStatus.ACCEPTED);
		}
		JsonObject params = JsonRpc.getParams(message);
		switch (rpcMethod) {
			case McpConstants.METHOD_INITIALIZE: {
				String requested = env.getString("mcp_request_protocol_version");
				if (requested == null) {
					return jsonRpcError(id, HttpStatus.BAD_REQUEST, McpConstants.ERROR_INVALID_PARAMS, "initialize request has no protocolVersion", null);
				}
				// MCP-LEGACY-LIFECYCLE-initialization: respond with the same version if supported, else the server's version
				String ours = env.getString("mcp_protocol_version");
				if (!requested.equals(ours)) {
					eventLog.log(getName(), args("msg", "Client requested a protocol version this server does not support; responding with the server's version as the specification requires",
						"requested", requested, "responding_with", ours, "result", ConditionResult.INFO));
				}
				env.putBoolean("mcp_legacy_initialize_seen", true);
				JsonObject result = new JsonObject();
				result.addProperty("protocolVersion", ours);
				result.add("capabilities", toolsCapability());
				result.add("serverInfo", serverInfo());
				return resultResponse(id, result);
			}
			case McpConstants.METHOD_TOOLS_LIST:
				return resultResponse(id, toolsListResult());
			case McpConstants.METHOD_TOOLS_CALL:
				return toolsCall(id, params, false);
			case McpConstants.METHOD_PING:
				return resultResponse(id, new JsonObject());
			default:
				return jsonRpcError(id, HttpStatus.OK, McpConstants.ERROR_METHOD_NOT_FOUND, "Method not found", null);
		}
	}

	// ---- MCP responses --------------------------------------------------------------------

	private JsonObject completeResult() {
		JsonObject result = new JsonObject();
		result.addProperty("resultType", McpConstants.RESULT_TYPE_COMPLETE);
		return result;
	}

	private JsonObject withServerInfo(JsonObject result) {
		JsonObject meta = new JsonObject();
		meta.add(McpConstants.META_SERVER_INFO, serverInfo());
		result.add("_meta", meta);
		return result;
	}

	private JsonObject serverInfo() {
		JsonObject info = new JsonObject();
		info.addProperty("name", "OpenID Foundation conformance suite MCP test server");
		info.addProperty("version", "test");
		return info;
	}

	private JsonObject toolsCapability() {
		JsonObject capabilities = new JsonObject();
		capabilities.add("tools", new JsonObject());
		return capabilities;
	}

	private JsonObject discoverResult() {
		JsonObject result = completeResult();
		JsonArray versions = new JsonArray();
		for (String v : env.getString("mcp_supported_protocol_versions").split(" ")) {
			versions.add(v);
		}
		result.add("supportedVersions", versions);
		result.add("capabilities", toolsCapability());
		return result;
	}

	private JsonObject toolsListResult() {
		JsonObject result = completeResult();
		JsonObject tool = new JsonObject();
		tool.addProperty("name", McpConstants.TEST_TOOL_NAME);
		tool.addProperty("title", "Echo");
		tool.addProperty("description", TOOL_DESCRIPTION);
		JsonObject schema = new JsonObject();
		schema.addProperty("type", "object");
		JsonObject props = new JsonObject();
		JsonObject text = new JsonObject();
		text.addProperty("type", "string");
		text.addProperty("description", "Text to echo back");
		props.add("text", text);
		schema.add("properties", props);
		JsonArray required = new JsonArray();
		required.add("text");
		schema.add("required", required);
		tool.add("inputSchema", schema);
		JsonArray tools = new JsonArray();
		tools.add(tool);
		result.add("tools", tools);
		return result;
	}

	private Object toolsCall(JsonElement id, JsonObject params, boolean modern) {
		String name = params == null || !params.has("name") || !params.get("name").isJsonPrimitive() ? null : OIDFJSON.getString(params.get("name"));
		if (!McpConstants.TEST_TOOL_NAME.equals(name)) {
			// MCP-TOOLS-error-handling: unknown tool is a protocol error (-32602)
			return jsonRpcError(id, modern ? HttpStatus.BAD_REQUEST : HttpStatus.OK, McpConstants.ERROR_INVALID_PARAMS, "Unknown tool: " + name, null);
		}
		JsonElement arguments = params.get("arguments");
		String textArg = arguments != null && arguments.isJsonObject() && arguments.getAsJsonObject().has("text")
			&& arguments.getAsJsonObject().get("text").isJsonPrimitive()
			? OIDFJSON.getString(arguments.getAsJsonObject().get("text")) : null;
		JsonObject result = modern ? completeResult() : new JsonObject();
		JsonArray content = new JsonArray();
		JsonObject text = new JsonObject();
		text.addProperty("type", "text");
		if (textArg == null) {
			// MCP-TOOLS-error-handling: tool execution errors go in the result with isError true
			text.addProperty("text", "Missing required argument 'text'");
			content.add(text);
			result.add("content", content);
			result.addProperty("isError", true);
		} else {
			text.addProperty("text", textArg);
			content.add(text);
			result.add("content", content);
			result.addProperty("isError", false);
		}
		ResponseEntity<Object> response = resultResponse(id, modern ? withServerInfo(result) : result);
		if (textArg != null) {
			onToolCallSucceeded();
		}
		return response;
	}

	/**
	 * Called after a successful tools/call. The happy-flow module finishes the test here.
	 */
	protected void onToolCallSucceeded() {
	}

	private ResponseEntity<Object> resultResponse(JsonElement id, JsonObject result) {
		return new ResponseEntity<Object>(JsonRpc.result(id, result), jsonHeaders(), HttpStatus.OK);
	}

	private ResponseEntity<Object> jsonRpcError(JsonElement id, HttpStatus status, int code, String message, JsonObject data) {
		return new ResponseEntity<Object>(JsonRpc.error(id, code, message, data), jsonHeaders(), status);
	}

	/**
	 * Answers with the HTTP status / JSON-RPC error a condition recorded in `mcp_request_error`.
	 */
	private Object errorResponse(JsonElement id) {
		JsonObject error = env.getObject(AbstractMcpRequestCheck.ERROR_KEY);
		HttpStatus status = HttpStatus.valueOf(OIDFJSON.getInt(error.get("http_status")));
		String message = OIDFJSON.getString(error.get("message"));
		if (!error.has("code")) {
			return new ResponseEntity<Object>(message, new HttpHeaders(), status);
		}
		JsonObject data = error.has("data") && error.get("data").isJsonObject() ? error.getAsJsonObject("data") : null;
		return jsonRpcError(id, status, OIDFJSON.getInt(error.get("code")), message, data);
	}

	/**
	 * RFC 9728 §5.1 / MCP-DISCOVERY-protected-resource-metadata-discovery-requirements: 401 with a
	 * `WWW-Authenticate: Bearer` challenge naming `resource_metadata`, plus the `scope` the
	 * resource requires (MCP-AUTHZ-scope-selection-strategy). RFC 6750 §3.1: no `error` code when
	 * the request carried no token at all.
	 */
	private Object unauthorizedResponse() {
		StringBuilder challenge = new StringBuilder("Bearer");
		if ("invalid".equals(env.getString("mcp_token_outcome"))) {
			challenge.append(" error=\"invalid_token\",");
		}
		challenge.append(" resource_metadata=\"").append(env.getString("resource_metadata_url")).append('"');
		challenge.append(", scope=\"").append(env.getString("mcp_required_scope")).append('"');
		HttpHeaders headers = new HttpHeaders();
		headers.set(HttpHeaders.WWW_AUTHENTICATE, challenge.toString());
		return new ResponseEntity<Object>(null, headers, HttpStatus.UNAUTHORIZED);
	}
}
