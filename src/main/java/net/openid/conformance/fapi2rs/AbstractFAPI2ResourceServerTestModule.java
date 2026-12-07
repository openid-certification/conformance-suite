package net.openid.conformance.fapi2rs;

import com.google.gson.JsonObject;
import net.openid.conformance.condition.client.AddAudToRequestObject;
import net.openid.conformance.condition.client.AddClientIdToRequestObject;
import net.openid.conformance.condition.client.AddCodeVerifierToTokenEndpointRequest;
import net.openid.conformance.condition.client.AddExpToRequestObject;
import net.openid.conformance.condition.client.AddFAPIInteractionIdToPAREndpointRequest;
import net.openid.conformance.condition.client.AddFAPIInteractionIdToResourceEndpointRequest;
import net.openid.conformance.condition.client.AddFAPIInteractionIdToTokenEndpointRequest;
import net.openid.conformance.condition.client.AddIssToRequestObject;
import net.openid.conformance.condition.client.AddMTLSEndpointAliasesToEnvironment;
import net.openid.conformance.condition.client.AddNbfToRequestObject;
import net.openid.conformance.condition.client.AddStateToAuthorizationEndpointRequest;
import net.openid.conformance.condition.client.BuildRequestObjectByReferenceRedirectToAuthorizationEndpoint;
import net.openid.conformance.condition.client.BuildRequestObjectPostToPAREndpoint;
import net.openid.conformance.condition.client.CallPAREndpoint;
import net.openid.conformance.condition.client.CallProtectedResource;
import net.openid.conformance.condition.client.CallTokenEndpointAndReturnFullResponse;
import net.openid.conformance.condition.client.CheckForAccessTokenValue;
import net.openid.conformance.condition.client.CheckIfAuthorizationEndpointError;
import net.openid.conformance.condition.client.CheckIfTokenEndpointResponseError;
import net.openid.conformance.condition.client.CheckPAREndpointResponse201WithNoError;
import net.openid.conformance.condition.client.CheckTokenEndpointHttpStatus200;
import net.openid.conformance.condition.client.ConvertAuthorizationEndpointRequestToRequestObject;
import net.openid.conformance.condition.client.CreateAuthorizationEndpointRequestFromClientInformation;
import net.openid.conformance.condition.client.CreateEmptyResourceEndpointRequestHeaders;
import net.openid.conformance.condition.client.CreateRandomFAPIInteractionId;
import net.openid.conformance.condition.client.CreateRandomStateValue;
import net.openid.conformance.condition.client.CreateRedirectUri;
import net.openid.conformance.condition.client.CreateTokenEndpointRequestForAuthorizationCodeGrant;
import net.openid.conformance.condition.client.ExtractAccessTokenFromTokenResponse;
import net.openid.conformance.condition.client.ExtractAuthorizationCodeFromAuthorizationResponse;
import net.openid.conformance.condition.client.ExtractJWKsFromStaticClientConfiguration;
import net.openid.conformance.condition.client.ExtractMTLSCertificatesFromConfiguration;
import net.openid.conformance.condition.client.ExtractRequestUriFromPARResponse;
import net.openid.conformance.condition.client.GetDynamicServerConfiguration;
import net.openid.conformance.condition.client.GetResourceEndpointConfiguration;
import net.openid.conformance.condition.client.GetStaticClientConfiguration;
import net.openid.conformance.condition.client.SetAuthorizationEndpointRequestResponseTypeToCode;
import net.openid.conformance.condition.client.SetProtectedResourceUrlToSingleResourceEndpoint;
import net.openid.conformance.condition.client.SignRequestObject;
import net.openid.conformance.sequence.client.CreateJWTClientAuthenticationAssertionWithIssAudAndAddToTokenEndpointRequest;
import net.openid.conformance.sequence.client.SetupPkceAndAddToAuthorizationRequest;
import net.openid.conformance.testmodule.AbstractRedirectServerTestModule;

/**
 * Base for tests where a <em>resource server</em> is under test and the authorization server is not.
 *
 * <p>The module obtains an access token with the FAPI 2.0 Message Signing authorization code flow
 * (signed request object at PAR, private_key_jwt, PKCE, mTLS sender-constrained tokens) but makes
 * <strong>no assertions about the authorization server</strong>: it only stops if a step fails to
 * produce what the next one needs (no request_uri, an error at the authorization endpoint, no access
 * token). The authorization server's conformance is assumed to be certified separately.
 *
 * <p>Once a token is held, {@link #onAccessTokenObtained()} hands over to the subclass, which tests
 * the resource server, typically via {@link #callResourceEndpoint()}, and finishes the test.
 *
 * <p>Configuration used: server.discoveryUrl, client.client_id, client.scope, client.jwks (private),
 * mtls.cert, mtls.key, resource.resourceUrl.
 *
 * SPIKE: fixed to one flow; FAPI2 variants (DPoP, mTLS client auth, unsigned PAR) are not supported.
 */
public abstract class AbstractFAPI2ResourceServerTestModule extends AbstractRedirectServerTestModule {

	protected static final String OBTAIN_TOKEN_BLOCK = "Obtain an access token (authorization server not under test)";

	@Override
	public void configure(JsonObject config, String baseUrl, String externalUrlOverride, String baseMtlsUrl) {
		env.putString("base_url", baseUrl);
		env.putString("base_mtls_url", baseMtlsUrl);
		env.putObject("config", config);
		env.putString("external_url_override", externalUrlOverride);

		eventLog.startBlock("Load configuration");

		callAndStopOnFailure(CreateRedirectUri.class);
		exposeEnvString("redirect_uri");

		callAndStopOnFailure(GetDynamicServerConfiguration.class);
		// uses the mtls_endpoint_aliases where published, otherwise the plain endpoints
		callAndStopOnFailure(AddMTLSEndpointAliasesToEnvironment.class);

		callAndStopOnFailure(GetStaticClientConfiguration.class);
		exposeEnvString("client_id");
		callAndStopOnFailure(ExtractJWKsFromStaticClientConfiguration.class);
		callAndStopOnFailure(ExtractMTLSCertificatesFromConfiguration.class);

		callAndStopOnFailure(GetResourceEndpointConfiguration.class);
		callAndStopOnFailure(SetProtectedResourceUrlToSingleResourceEndpoint.class);
		exposeEnvString("protected_resource_url");

		onConfigure();

		eventLog.endBlock();

		setStatus(Status.CONFIGURED);
		fireSetupDone();
	}

	/** Hook for subclass configuration, e.g. loading authorization_details from the config. */
	protected void onConfigure() {
	}

	/** Hook to add to 'authorization_endpoint_request' before it becomes the request object (e.g. RAR). */
	protected void customizeAuthorizationRequest() {
	}

	/** Hook to add to 'token_endpoint_request_form_parameters' before the token call (e.g. 'resource'). */
	protected void customizeTokenEndpointRequest() {
	}

	/** Called with 'access_token' in the environment. The subclass tests the resource server and finishes the test. */
	protected abstract void onAccessTokenObtained();

	@Override
	public void start() {
		setStatus(Status.RUNNING);

		eventLog.startBlock(OBTAIN_TOKEN_BLOCK + ": pushed authorization request");

		callAndStopOnFailure(CreateAuthorizationEndpointRequestFromClientInformation.class);
		callAndStopOnFailure(CreateRandomStateValue.class);
		callAndStopOnFailure(AddStateToAuthorizationEndpointRequest.class);
		callAndStopOnFailure(SetAuthorizationEndpointRequestResponseTypeToCode.class);
		call(new SetupPkceAndAddToAuthorizationRequest());
		customizeAuthorizationRequest();

		callAndStopOnFailure(ConvertAuthorizationEndpointRequestToRequestObject.class);
		callAndStopOnFailure(AddNbfToRequestObject.class);
		callAndStopOnFailure(AddExpToRequestObject.class);
		callAndStopOnFailure(AddAudToRequestObject.class);
		callAndStopOnFailure(AddIssToRequestObject.class);
		callAndStopOnFailure(AddClientIdToRequestObject.class);
		callAndStopOnFailure(SignRequestObject.class);

		callAndStopOnFailure(BuildRequestObjectPostToPAREndpoint.class);
		mapClientAuthKeys("pushed_authorization_request_form_parameters", "pushed_authorization_request_endpoint_request_headers");
		call(sequence(CreateJWTClientAuthenticationAssertionWithIssAudAndAddToTokenEndpointRequest.class));
		unmapClientAuthKeys();
		callAndStopOnFailure(CreateRandomFAPIInteractionId.class);
		callAndStopOnFailure(AddFAPIInteractionIdToPAREndpointRequest.class);

		callAndStopOnFailure(CallPAREndpoint.class);
		callAndStopOnFailure(CheckPAREndpointResponse201WithNoError.class);
		callAndStopOnFailure(ExtractRequestUriFromPARResponse.class);
		callAndStopOnFailure(BuildRequestObjectByReferenceRedirectToAuthorizationEndpoint.class);

		eventLog.endBlock();

		performRedirect();
	}

	@Override
	protected void processCallback() {
		eventLog.startBlock(OBTAIN_TOKEN_BLOCK + ": authorization code exchange");

		env.mapKey("authorization_endpoint_response", "callback_query_params");
		callAndStopOnFailure(CheckIfAuthorizationEndpointError.class);
		callAndStopOnFailure(ExtractAuthorizationCodeFromAuthorizationResponse.class);

		callAndStopOnFailure(CreateTokenEndpointRequestForAuthorizationCodeGrant.class);
		mapClientAuthKeys("token_endpoint_request_form_parameters", "token_endpoint_request_headers");
		call(sequence(CreateJWTClientAuthenticationAssertionWithIssAudAndAddToTokenEndpointRequest.class));
		unmapClientAuthKeys();
		callAndStopOnFailure(AddCodeVerifierToTokenEndpointRequest.class);
		callAndStopOnFailure(CreateRandomFAPIInteractionId.class);
		callAndStopOnFailure(AddFAPIInteractionIdToTokenEndpointRequest.class);
		customizeTokenEndpointRequest();

		callAndStopOnFailure(CallTokenEndpointAndReturnFullResponse.class);
		callAndStopOnFailure(CheckTokenEndpointHttpStatus200.class);
		callAndStopOnFailure(CheckIfTokenEndpointResponseError.class);
		callAndStopOnFailure(CheckForAccessTokenValue.class);
		callAndStopOnFailure(ExtractAccessTokenFromTokenResponse.class);

		eventLog.endBlock();

		onAccessTokenObtained();
	}

	/**
	 * Calls the configured resource endpoint over mTLS with the access token and a new
	 * x-fapi-interaction-id. The response is left in 'resource_endpoint_response_full'.
	 */
	protected void callResourceEndpoint() {
		callAndStopOnFailure(CreateEmptyResourceEndpointRequestHeaders.class);
		callAndStopOnFailure(CreateRandomFAPIInteractionId.class);
		callAndStopOnFailure(AddFAPIInteractionIdToResourceEndpointRequest.class);
		callAndStopOnFailure(CallProtectedResource.class);
	}
}
