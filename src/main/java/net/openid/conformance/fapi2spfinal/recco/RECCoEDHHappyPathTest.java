package net.openid.conformance.fapi2spfinal.recco;

import net.openid.conformance.condition.Condition.ConditionResult;
import net.openid.conformance.condition.client.EnsureHttpStatusCodeIs200;
import net.openid.conformance.condition.client.RECCoAddEdhServerIdAsResourceToTokenEndpointRequest;
import net.openid.conformance.condition.client.RECCoEnsureEdhResponseContainsData;
import net.openid.conformance.condition.common.RARSupport;
import net.openid.conformance.fapi2rs.AbstractFAPI2ResourceServerTestModule;
import net.openid.conformance.testmodule.PublishTestModule;

@PublishTestModule(
	testName = "recco-edh-happy-path",
	displayName = "RECCo: EDH happy path (alpha - spike)",
	summary = "Ensure the EDH serves data for a valid access token presented over the certificate it is bound to. " +
		"The suite plays the ATP; the CCS issues the token and is not under test, so the steps at the CCS only stop the test if no access token is obtained.\n" +
		"• Call the POST PAR endpoint at the CCS with authorization_details whose edh_server_id is the EDH under test\n" +
		"• Expect 201 - Store the request_uri\n" +
		"• Redirect the user to authorise the permission at the CCS as the test consumer\n" +
		"• Call the POST token endpoint at the CCS with exactly one resource parameter set to the EDH's identifier\n" +
		"• Expect 200 - Store the access token\n" +
		"• Call the EDH data endpoint (resource.resourceUrl; Directory lookup pending) for a test meter point over mTLS with the test client's certificate\n" +
		"• Expect 200 - Validate data is returned",
	profile = "RECCo",
	configurationFields = {
		"server.discoveryUrl",
		"client.client_id",
		"client.scope",
		"client.jwks",
		"mtls.key",
		"mtls.cert",
		"resource.resourceUrl",
		"resource.richAuthorizationRequest"
	}
)
public class RECCoEDHHappyPathTest extends AbstractFAPI2ResourceServerTestModule {

	@Override
	protected void onConfigure() {
		callAndStopOnFailure(RARSupport.ExtractRARFromConfig.class);
	}

	@Override
	protected void customizeAuthorizationRequest() {
		callAndStopOnFailure(RARSupport.AddRARToAuthorizationEndpointRequest.class);
	}

	@Override
	protected void customizeTokenEndpointRequest() {
		callAndStopOnFailure(RECCoAddEdhServerIdAsResourceToTokenEndpointRequest.class);
	}

	@Override
	protected void onAccessTokenObtained() {
		eventLog.startBlock("EDH data endpoint (under test)");

		callResourceEndpoint();

		env.mapKey("endpoint_response", "resource_endpoint_response_full");
		callAndContinueOnFailure(EnsureHttpStatusCodeIs200.class, ConditionResult.FAILURE);
		env.unmapKey("endpoint_response");
		callAndContinueOnFailure(RECCoEnsureEdhResponseContainsData.class, ConditionResult.FAILURE);

		eventLog.endBlock();

		fireTestFinished();
	}
}
