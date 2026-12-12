package net.openid.conformance.fapi2spfinal;

import com.google.gson.JsonObject;
import net.openid.conformance.condition.Condition;
import net.openid.conformance.condition.client.AddJwksUriToDynamicRegistrationRequest;
import net.openid.conformance.condition.client.AddMTLSEndpointAliasesToEnvironment;
import net.openid.conformance.condition.client.AddRedirectUriToDynamicRegistrationRequest;
import net.openid.conformance.condition.client.AddSoftwareStatementToDynamicRegistrationRequest;
import net.openid.conformance.condition.client.AddTlsClientAuthSubjectDnToDynamicRegistrationRequest;
import net.openid.conformance.condition.client.AddTokenEndpointAuthMethodToDynamicRegistrationRequestFromEnvironment;
import net.openid.conformance.condition.client.CallClientConfigurationEndpoint;
import net.openid.conformance.condition.client.CheckClientConfigurationAccessTokenFromClientConfigurationEndpoint;
import net.openid.conformance.condition.client.CheckClientConfigurationUriFromClientConfigurationEndpoint;
import net.openid.conformance.condition.client.CheckClientIdFromClientConfigurationEndpoint;
import net.openid.conformance.condition.client.CheckForAccessTokenValue;
import net.openid.conformance.condition.client.CheckIfTokenEndpointResponseError;
import net.openid.conformance.condition.client.CheckTokenEndpointHttpStatus200;
import net.openid.conformance.condition.client.CheckRedirectUrisFromClientConfigurationEndpoint;
import net.openid.conformance.condition.client.CheckRegistrationClientEndpointContentType;
import net.openid.conformance.condition.client.CheckRegistrationClientEndpointContentTypeHttpStatus200;
import net.openid.conformance.condition.client.CheckScopesFromDynamicRegistrationEndpointContainRequiredScopes;
import net.openid.conformance.condition.client.ClientManagementEndpointAndAccessTokenRequired;
import net.openid.conformance.condition.client.CopyOrgJwksFromDynamicRegistrationTemplateToClientConfiguration;
import net.openid.conformance.condition.client.CopyScopeFromDynamicRegistrationTemplateToClientConfiguration;
import net.openid.conformance.condition.client.CreateEmptyDynamicRegistrationRequest;
import net.openid.conformance.condition.client.CreateTokenEndpointRequestForClientCredentialsGrant;
import net.openid.conformance.condition.client.EnsureScopeInClientConfigurationContainsOpenId;
import net.openid.conformance.condition.client.EnsureScopeInClientConfigurationDoesNotContainOpenId;
import net.openid.conformance.condition.client.ExtractAccessTokenFromTokenResponse;
import net.openid.conformance.condition.client.ExtractClientNameFromStoredConfig;
import net.openid.conformance.condition.client.ExtractJWKSDirectFromClientConfiguration;
import net.openid.conformance.condition.client.ExtractMTLSCertificatesFromConfiguration;
import net.openid.conformance.condition.client.ExtractJwksUriFromSoftwareStatement;
import net.openid.conformance.condition.client.VerifyRedirectUriContainedInSoftwareStatement;
import net.openid.conformance.condition.client.GetDynamicServerConfiguration;
import net.openid.conformance.condition.client.GetOauthDynamicServerConfiguration;
import net.openid.conformance.condition.client.SetResponseTypeCodeInDynamicRegistrationRequest;
import net.openid.conformance.condition.client.StoreOriginalClientConfiguration;
import net.openid.conformance.condition.client.UnregisterDynamicallyRegisteredClient;
import net.openid.conformance.condition.client.ValidateMTLSCertificatesHeader;
import net.openid.conformance.condition.common.CheckDistinctKeyIdValueInClientJWKs;
import net.openid.conformance.sequence.ConditionSequence;
import net.openid.conformance.sequence.client.CallDynamicRegistrationEndpointAndVerifySuccessfulResponse;
import net.openid.conformance.testmodule.TestFailureException;
import net.openid.conformance.variant.ClientAuthType;
import net.openid.conformance.variant.ConfigurationFields;
import net.openid.conformance.variant.FAPI2FinalOPProfile;
import net.openid.conformance.variant.VariantConfigurationFields;
import net.openid.conformance.variant.VariantHidesConfigurationFields;

import java.util.function.Supplier;

@ConfigurationFields({
	"directory.discoveryUrl",
	"directory.client_id",
	"directory.apibase"
})
// The DCR modules override configureClient() to call ExtractDirectoryConfiguration instead of
// GetStaticClientConfiguration, and do not use a second client. Hide the inherited
// AbstractFAPI2SPFinalServerTestModule fields that this flow never consumes so they
// don't appear in the form for the Brazil and Chile DCR test plans.
@VariantHidesConfigurationFields(parameter = FAPI2FinalOPProfile.class, value = "openbanking_brazil", configurationFields = {
	"client.client_id",
	"client2.client_id",
	"client2.scope",
	"client2.jwks",
	"client2.org_jwks",
	"client2.dpop_signing_alg",
	"mtls2.key",
	"mtls2.cert",
	"mtls2.ca"
})
// The CMF Directorio authenticates the suite with a client secret and issues the software statement
// from an endpoint the tester configures, instead of one built from directory.apibase.
@VariantConfigurationFields(parameter = FAPI2FinalOPProfile.class, value = "openbanking_chile", configurationFields = {
	"directory.client_secret",
	"directory.software_statement_endpoint"
})
@VariantHidesConfigurationFields(parameter = FAPI2FinalOPProfile.class, value = "openbanking_chile", configurationFields = {
	"directory.apibase",
	"client.client_id",
	"client2.client_id",
	"client2.scope",
	"client2.jwks",
	"client2.org_jwks",
	"client2.dpop_signing_alg",
	"mtls2.key",
	"mtls2.cert",
	"mtls2.ca"
})
public abstract class AbstractFAPI2SPFinalDCR extends AbstractFAPI2SPFinalServerTestModule {
	protected void getSsa() {

		Supplier<? extends ConditionSequence> directoryConfigurationSteps = profileBehavior.getDirectoryConfigurationSteps();
		if (directoryConfigurationSteps == null) {
			throw new TestFailureException(getId(), "Dynamic client registration is not supported for the selected FAPI profile");
		}

		eventLog.startBlock("Obtain access token for directory and retrieve a software statement");

		call(sequence(directoryConfigurationSteps));

		env.mapKey("config", "directory_config");
		env.mapKey("server", "directory_server");
		env.mapKey("client", "directory_client");
		env.mapKey("access_token", "directory_access_token");
		env.mapKey("discovery_endpoint_response", "directory_discovery_endpoint_response");

		if(isOpenId) {
			callAndStopOnFailure(GetDynamicServerConfiguration.class);
		} else {
			callAndStopOnFailure(GetOauthDynamicServerConfiguration.class);
		}

		// this overwrites the non-directory values; we will have to replace them below
		callAndContinueOnFailure(AddMTLSEndpointAliasesToEnvironment.class, Condition.ConditionResult.FAILURE, "RFC8705-5");

		callAndStopOnFailure(CreateTokenEndpointRequestForClientCredentialsGrant.class);

		mapClientAuthKeys("token_endpoint_request_form_parameters", "token_endpoint_request_headers");
		call(sequence(profileBehavior.getDirectoryTokenRequestSteps()));
		unmapClientAuthKeys();

		callSenderConstrainedTokenEndpoint();
		callAndStopOnFailure(CheckTokenEndpointHttpStatus200.class);

		callAndStopOnFailure(CheckIfTokenEndpointResponseError.class);

		callAndStopOnFailure(CheckForAccessTokenValue.class);

		callAndStopOnFailure(ExtractAccessTokenFromTokenResponse.class);

		env.unmapKey("server");
		env.unmapKey("client");
		env.unmapKey("discovery_endpoint_response");
		env.unmapKey("config");
		env.unmapKey("access_token");

		// restore MTLS aliases to the values for the server being tested
		callAndContinueOnFailure(AddMTLSEndpointAliasesToEnvironment.class, Condition.ConditionResult.FAILURE, "RFC8705-5");

		fetchSoftwareStatement();

		eventLog.endBlock();
	}

	/**
	 * Obtain a software statement from the directory, using the directory access token from {@link #getSsa()}.
	 */
	protected void fetchSoftwareStatement() {
		call(sequence(profileBehavior.getSoftwareStatementRequestSteps()));
	}

	@Override
	protected void configureClient() {
		ClientAuthType clientAuthType = getVariant(ClientAuthType.class);
		String clientAuth = clientAuthType.toString();
		if (clientAuthType == ClientAuthType.MTLS) {
			// the FAPI auth type variant doesn't use the name required for the registration request as per
			// https://datatracker.ietf.org/doc/html/rfc8705#section-2.1.1
			clientAuth = "tls_client_auth";
		}
		env.putString("client_auth_type", clientAuth);

		// the scope in the test configuration is what gets registered and requested, and the id_token
		// checks on the token response follow the 'openid' variant, so the two must agree
		if (isOpenId) {
			callAndStopOnFailure(EnsureScopeInClientConfigurationContainsOpenId.class, "OIDCC-3.1.2.1");
		} else {
			callAndStopOnFailure(EnsureScopeInClientConfigurationDoesNotContainOpenId.class, "OIDCC-3.1.2.1");
		}

		callAndContinueOnFailure(ValidateMTLSCertificatesHeader.class, Condition.ConditionResult.WARNING);
		callAndContinueOnFailure(ExtractMTLSCertificatesFromConfiguration.class, Condition.ConditionResult.FAILURE);

		// normally our DCR tests create a key on the fly to use, but in this case the key has to be registered
		// manually with the central directory so we must use user supplied keys
		callAndStopOnFailure(ExtractJWKSDirectFromClientConfiguration.class);

		callAndContinueOnFailure(CheckDistinctKeyIdValueInClientJWKs.class, Condition.ConditionResult.FAILURE, "RFC7517-4.5");

		getSsa();

		eventLog.startBlock("Perform Dynamic Client Registration");

		callAndStopOnFailure(StoreOriginalClientConfiguration.class);
		callAndStopOnFailure(ExtractClientNameFromStoredConfig.class);

		setupJwksUri();

		// create basic dynamic registration request
		callAndStopOnFailure(CreateEmptyDynamicRegistrationRequest.class);

		call(sequence(profileBehavior.getDynamicRegistrationRequestSteps()));

		if (clientAuthType == ClientAuthType.MTLS) {
			callAndStopOnFailure(AddTlsClientAuthSubjectDnToDynamicRegistrationRequest.class);
		}

		addJwksToRequest();
		callAndStopOnFailure(AddTokenEndpointAuthMethodToDynamicRegistrationRequestFromEnvironment.class);
		callAndStopOnFailure(SetResponseTypeCodeInDynamicRegistrationRequest.class);
		validateSsa();
		callAndStopOnFailure(AddRedirectUriToDynamicRegistrationRequest.class);

		addSoftwareStatementToRegistrationRequest();

		callRegistrationEndpoint();
	}

	protected void addJwksToRequest() {
		call(condition(AddJwksUriToDynamicRegistrationRequest.class)
			.onFail(Condition.ConditionResult.FAILURE)
			.requirements("RFC7591-2")
			.requirements(profileBehavior.dcrJwksUriRequirements()));
	}

	protected void setupJwksUri() {
		// the jwks is hosted on the directory, we must use the url in the software statement
		callAndStopOnFailure(ExtractJwksUriFromSoftwareStatement.class, profileBehavior.dcrJwksUriRequirements());
	}

	protected void validateSsa() {
		callAndContinueOnFailure(VerifyRedirectUriContainedInSoftwareStatement.class, Condition.ConditionResult.FAILURE,
			profileBehavior.dcrRedirectUriInSsaRequirements());
	}

	protected void addSoftwareStatementToRegistrationRequest() {
		callAndStopOnFailure(AddSoftwareStatementToDynamicRegistrationRequest.class);
	}

	protected void callRegistrationEndpoint() {
		call(sequence(CallDynamicRegistrationEndpointAndVerifySuccessfulResponse.class));

		call(condition(ClientManagementEndpointAndAccessTokenRequired.class)
			.onFail(Condition.ConditionResult.FAILURE)
			.dontStopOnFailure()
			.requirements("RFC7592-2")
			.requirements(profileBehavior.dcrClientManagementRequirements()));

		call(condition(CheckScopesFromDynamicRegistrationEndpointContainRequiredScopes.class)
			.onFail(Condition.ConditionResult.FAILURE)
			.dontStopOnFailure()
			.requirements("RFC7591-2", "RFC7591-3.2.1")
			.requirements(profileBehavior.dcrScopesRequirements()));

		// The tests expect scope to be part of the 'client' object, but it may not be in the dcr response so copy across
		callAndStopOnFailure(CopyScopeFromDynamicRegistrationTemplateToClientConfiguration.class);
		callAndStopOnFailure(CopyOrgJwksFromDynamicRegistrationTemplateToClientConfiguration.class);

		eventLog.endBlock();
	}

	@Override
	protected void onPostAuthorizationFlowComplete() {
		eventLog.startBlock("Retrieve client configuration (twice)");

		getClientDetails();

		// a second call; if the client registration token was rotated this checks the new token works
		// (and also matches the requirements of the RP DCR test so we can run RP tests against OP tests)
		getClientDetails();

		eventLog.startBlock("Delete client");

		deleteClient();

		super.onPostAuthorizationFlowComplete();
	}

	protected void getClientDetails() {
		env.removeObject("registration_client_endpoint_request_body"); // so a 'GET' is made
		callAndStopOnFailure(CallClientConfigurationEndpoint.class, "OIDCD-4.2");
		callAndContinueOnFailure(CheckRegistrationClientEndpointContentTypeHttpStatus200.class, Condition.ConditionResult.FAILURE, "OIDCD-4.3");
		callAndContinueOnFailure(CheckRegistrationClientEndpointContentType.class, Condition.ConditionResult.FAILURE, "OIDCD-4.3");
		callAndContinueOnFailure(CheckClientIdFromClientConfigurationEndpoint.class, Condition.ConditionResult.FAILURE, "RFC7592-3");
		callAndContinueOnFailure(CheckRedirectUrisFromClientConfigurationEndpoint.class, Condition.ConditionResult.FAILURE, "RFC7592-3");
		callAndContinueOnFailure(CheckClientConfigurationUriFromClientConfigurationEndpoint.class, Condition.ConditionResult.FAILURE, "RFC7592-3");
		callAndContinueOnFailure(CheckClientConfigurationAccessTokenFromClientConfigurationEndpoint.class, Condition.ConditionResult.FAILURE, "RFC7592-3");
	}

	protected void deleteClient() {
		call(condition(UnregisterDynamicallyRegisteredClient.class)
			.onFail(Condition.ConditionResult.FAILURE)
			.dontStopOnFailure()
			.requirements("RFC7592-2.3")
			.requirements(profileBehavior.dcrClientDeletionRequirements()));
		// when we just deregistered the client, so prevent cleanup from trying to do so again
		JsonObject client = env.getObject("client");
		client.remove("registration_client_uri");
		client.remove("registration_access_token");
	}

	public void unregisterClient1() {
		eventLog.startBlock("Unregister dynamically registered client");

		call(condition(UnregisterDynamicallyRegisteredClient.class)
			.skipIfObjectsMissing("client")
			.onSkip(Condition.ConditionResult.INFO)
			.onFail(Condition.ConditionResult.WARNING)
			.dontStopOnFailure());

		eventLog.endBlock();
	}

	@Override
	public void cleanup() {
		unregisterClient1();
	}
}
