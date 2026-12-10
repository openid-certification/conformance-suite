package net.openid.conformance.fapi2spfinal;

import com.google.gson.JsonObject;
import net.openid.conformance.testmodule.PublishTestModule;

@PublishTestModule(
	testName = "fapi2-security-profile-final-dcr-happy-flow",
	displayName = "FAPI2-Security-Profile-Final: DCR happy flow",
	summary = "Obtain a software statement, register a new client on the target authorization server and perform an authorization flow.",
	profile = "FAPI2-Security-Profile-Final"
)
public class FAPI2SPFinalDCRHappyFlow extends AbstractFAPI2SPFinalDCR {

	@Override
	protected void onConfigure(JsonObject config, String baseUrl) {
		super.onConfigure(config, baseUrl);
		call(profileBehavior.onConfigure());
	}

}
