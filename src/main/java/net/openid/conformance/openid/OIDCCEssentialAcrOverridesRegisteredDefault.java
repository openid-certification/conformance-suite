package net.openid.conformance.openid;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.client.AddEssentialAcrDistinctFromRegisteredDefault;
import net.openid.conformance.sequence.ConditionSequence;
import net.openid.conformance.testmodule.OIDFJSON;
import net.openid.conformance.testmodule.PublishTestModule;
import net.openid.conformance.testmodule.TestFailureException;
import net.openid.conformance.variant.ClientRegistration;
import net.openid.conformance.variant.VariantApplicableOnly;

import java.util.List;

@PublishTestModule(
	testName = "oidcc-essential-acr-overrides-registered-default",
	displayName = "OIDCC: essential ID Token ACR overrides the registered default",
	summary = "Registers the first advertised ACR as the client default and requests a different advertised ACR as essential. Sign in using the second context if available. A successful ID Token must contain that value. Skipped unless the OP advertises claims support and two distinct ACRs.",
	profile = "OIDCC"
)
@VariantApplicableOnly(parameter = ClientRegistration.class, values = "dynamic_client")
public class OIDCCEssentialAcrOverridesRegisteredDefault extends AbstractOIDCCServerTest {
	@Override
	protected void createDynamicClientRegistrationRequest() {
		if (!Boolean.TRUE.equals(env.getBoolean("server", "claims_parameter_supported"))) {
			fireTestSkipped("The OP does not advertise support for the claims parameter.");
		}
		JsonElement advertised = env.getElementFromObject("server", "acr_values_supported");
		List<String> acrs = advertised == null ? List.of() : OIDFJSON.convertJsonArrayToList(advertised.getAsJsonArray())
			.stream().filter(value -> !value.isBlank()).distinct().limit(2).toList();
		if (acrs.size() < 2) {
			fireTestSkipped("Two distinct advertised ACRs are needed to distinguish the individual claim from the registered default.");
		}
		super.createDynamicClientRegistrationRequest();
		JsonArray defaults = new JsonArray();
		defaults.add(acrs.get(0));
		env.getObject("dynamic_registration_request").add("default_acr_values", defaults);
		env.putString("requested_acr", acrs.get(1));
		eventLog.log(getName(), args("msg", "Registering the first ACR as the default and requesting the second at sign-in", "default", acrs.get(0), "essential", acrs.get(1)));
	}

	@Override
	protected ConditionSequence createAuthorizationRequestSequence() {
		return super.createAuthorizationRequestSequence()
			.then(condition(AddEssentialAcrDistinctFromRegisteredDefault.class).requirements("OIDCR-2", "OIDCC-5.5.1.1"));
	}

	@Override
	protected void onAuthorizationCallbackResponse() {
		JsonObject response = env.getObject("authorization_endpoint_response");
		String error = env.getString("authorization_endpoint_response", "error");
		if (error == null) {
			super.onAuthorizationCallbackResponse();
			return;
		}
		performGenericAuthorizationEndpointErrorResponseValidation();
		if (response.has("id_token") || response.has("access_token") || response.has("code")) {
			throw new TestFailureException(getId(), "An unsuccessful authentication must not issue tokens or a code.");
		}
		switch (error) {
			case "unmet_authentication_requirements" -> eventLog.log(getName(), "The OP reported it could not meet the requested authentication requirements.");
			case "invalid_request", "unauthorized_client", "unsupported_response_type", "invalid_scope", "server_error", "temporarily_unavailable" ->
				throw new TestFailureException(getId(), "The OP returned " + error + " rather than an authentication result.");
			default -> {
				eventLog.log(getName(), args("msg", "Confirm that authentication failed because the requested ACR could not be met; this error alone does not identify the reason.", "error", error));
				fireTestReviewNeeded();
			}
		}
		fireTestFinished();
	}
}
