package net.openid.conformance.fapi2spfinal;

import net.openid.conformance.condition.Condition;
import net.openid.conformance.condition.client.CallClientConfigurationEndpoint;
import net.openid.conformance.condition.client.CheckNoClientIdFromClientConfigurationEndpoint;
import net.openid.conformance.condition.client.EnsureHttpStatusCodeIs401;
import net.openid.conformance.condition.client.UnregisterDynamicallyRegisteredClientExpectingFailure;
import net.openid.conformance.testmodule.PublishTestModule;

@PublishTestModule(
	testName = "fapi2-security-profile-final-dcr-invalid-registration-access-token",
	displayName = "FAPI2-Security-Profile-Final: DCR invalid registration access token",
	summary = "Obtain a software statement, register a new client on the target authorization server then check behaviour of GET/DELETE operations when a bad access token.",
	profile = "FAPI2-Security-Profile-Final"
)
public class FAPI2SPFinalDCRInvalidRegistrationAccessToken extends AbstractFAPI2SPFinalDCR {

	@Override
	public void start() {
		setStatus(Status.RUNNING);

		String accessToken = env.getString("client", "registration_access_token");
		env.putString("client", "registration_access_token", "ivegotthisterriblepaininallthediodesdownmyleftside");

		eventLog.startBlock("Calling GET / DELETE on configuration endpoint with invalid access token");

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

		env.putString("client", "registration_access_token", accessToken);

		deleteClient();

		fireTestFinished();
	}

}
