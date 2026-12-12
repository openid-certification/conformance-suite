package net.openid.conformance.fapi2spfinal;

import com.google.gson.JsonObject;
import net.openid.conformance.condition.Condition;
import net.openid.conformance.condition.client.CallClientConfigurationEndpoint;
import net.openid.conformance.condition.client.CallPAREndpoint;
import net.openid.conformance.condition.client.CheckErrorFromParEndpointResponseErrorInvalidClient;
import net.openid.conformance.condition.client.CheckErrorFromTokenEndpointResponseErrorInvalidClient;
import net.openid.conformance.condition.client.CheckForAccessTokenValue;
import net.openid.conformance.condition.client.CheckIfTokenEndpointResponseError;
import net.openid.conformance.condition.client.CheckNoClientIdFromClientConfigurationEndpoint;
import net.openid.conformance.condition.client.CheckTokenEndpointHttpStatus200;
import net.openid.conformance.condition.client.CheckTokenEndpointHttpStatus400or401;
import net.openid.conformance.condition.client.CreateTokenEndpointRequestForClientCredentialsGrant;
import net.openid.conformance.condition.client.EnsureContentTypeJson;
import net.openid.conformance.condition.client.EnsureHttpStatusCodeIs400or401;
import net.openid.conformance.condition.client.EnsureHttpStatusCodeIs401;
import net.openid.conformance.condition.client.UnregisterDynamicallyRegisteredClient;
import net.openid.conformance.condition.client.UnregisterDynamicallyRegisteredClientExpectingFailure;
import net.openid.conformance.condition.client.ValidateErrorFromTokenEndpointResponseError;
import net.openid.conformance.testmodule.PublishTestModule;

@PublishTestModule(
	testName = "fapi2-security-profile-final-dcr-client-delete",
	displayName = "FAPI2-Security-Profile-Final: DCR client deletion",
	summary = "Obtain a software statement, register a new client on the target authorization server then check behaviour of GET/DELETE operations after client deletion.",
	profile = "FAPI2-Security-Profile-Final"
)
public class FAPI2SPFinalDCRClientDeletion extends AbstractFAPI2SPFinalDCR {

	private boolean clientDeleted = false;

	protected void performClientCredentialsGrant() {
		callAndStopOnFailure(CreateTokenEndpointRequestForClientCredentialsGrant.class);
		call(profileBehavior.setTokenEndpointScopeForClientCredentials());
		callSenderConstrainedTokenEndpoint();
	}

	protected void deleteClientAndVerifyConfigurationEndpointFails() {
		eventLog.startBlock("Deleting client then expecting GET / DELETE on configuration endpoint to fail");
		call(condition(UnregisterDynamicallyRegisteredClient.class)
			.onFail(Condition.ConditionResult.FAILURE)
			.dontStopOnFailure()
			.requirements("RFC7592-2.3")
			.requirements(profileBehavior.dcrClientDeletionRequirements()));

		callAndStopOnFailure(CallClientConfigurationEndpoint.class, "OIDCD-4.2");

		call(exec().mapKey("endpoint_response", "registration_client_endpoint_response"));

		callAndContinueOnFailure(EnsureHttpStatusCodeIs401.class, Condition.ConditionResult.FAILURE, "RFC7592-2.1");
		callAndContinueOnFailure(CheckNoClientIdFromClientConfigurationEndpoint.class, Condition.ConditionResult.FAILURE);

		call(exec().unmapKey("endpoint_response"));

		call(condition(UnregisterDynamicallyRegisteredClientExpectingFailure.class)
			.onFail(Condition.ConditionResult.FAILURE)
			.dontStopOnFailure()
			.requirements("RFC7592-2.3")
			.requirements(profileBehavior.dcrClientDeletionRequirements()));

		// we already deregistered the client, so prevent cleanup from trying to do so again
		JsonObject client = env.getObject("client");
		client.remove("registration_client_uri");
		client.remove("registration_access_token");

		eventLog.endBlock();
	}

	@Override
	public void start() {
		setStatus(Status.RUNNING);

		if (profileBehavior.dcrClientDeletionUsesClientCredentialsGrant()) {
			call(exec().startBlock("Verify that client_credentials grant can be used"));

			performClientCredentialsGrant();
			callAndContinueOnFailure(CheckTokenEndpointHttpStatus200.class, Condition.ConditionResult.FAILURE);
			callAndStopOnFailure(CheckIfTokenEndpointResponseError.class);
			callAndStopOnFailure(CheckForAccessTokenValue.class);

			deleteClientAndVerifyConfigurationEndpointFails();

			call(exec().startBlock("Verify that client_credentials grant fails now client has been deleted"));

			performClientCredentialsGrant();

			callAndContinueOnFailure(ValidateErrorFromTokenEndpointResponseError.class, Condition.ConditionResult.FAILURE);
			callAndContinueOnFailure(CheckTokenEndpointHttpStatus400or401.class, Condition.ConditionResult.FAILURE);
			callAndContinueOnFailure(CheckErrorFromTokenEndpointResponseErrorInvalidClient.class, Condition.ConditionResult.FAILURE);

			fireTestFinished();
		} else {
			performAuthorizationFlow();
		}
	}

	@Override
	protected void onPostAuthorizationFlowComplete() {
		deleteClientAndVerifyConfigurationEndpointFails();

		clientDeleted = true;
		eventLog.log(getName(), "Attempting authorization flow again to verify that authorization fails now client has been deleted");
		performAuthorizationFlow();
	}

	@Override
	protected void processParResponse() {
		if (!clientDeleted) {
			super.processParResponse();
			return;
		}

		eventLog.startBlock("Verify that PAR endpoint rejects deleted client");
		env.mapKey("endpoint_response", CallPAREndpoint.RESPONSE_KEY);
		callAndContinueOnFailure(EnsureContentTypeJson.class, Condition.ConditionResult.FAILURE, "PAR-2.3", "RFC6749-5.2");
		callAndContinueOnFailure(EnsureHttpStatusCodeIs400or401.class, Condition.ConditionResult.FAILURE, "PAR-2.3", "RFC6749-5.2");
		callAndContinueOnFailure(CheckErrorFromParEndpointResponseErrorInvalidClient.class, Condition.ConditionResult.FAILURE, "PAR-2.3", "RFC6749-5.2");
		env.unmapKey("endpoint_response");
		eventLog.endBlock();

		fireTestFinished();
	}

}
