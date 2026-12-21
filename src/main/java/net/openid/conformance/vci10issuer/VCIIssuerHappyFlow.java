package net.openid.conformance.vci10issuer;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import net.openid.conformance.condition.AddRandomFieldsToJsonObject;
import net.openid.conformance.condition.Condition;
import net.openid.conformance.condition.Condition.ConditionResult;
import net.openid.conformance.condition.client.AddRandomParameterToAuthorizationEndpointRequest;
import net.openid.conformance.condition.client.CallProtectedResource;
import net.openid.conformance.condition.client.EnsureIdTokenDoesNotContainNonRequestedClaims;
import net.openid.conformance.sequence.AbstractConditionSequence;
import net.openid.conformance.sequence.ConditionSequence;
import net.openid.conformance.testmodule.PublishTestModule;
import net.openid.conformance.variant.VCICredentialEncryption;
import net.openid.conformance.vci10issuer.condition.CheckForUnexpectedParametersInCredentialOffer;
import net.openid.conformance.vci10issuer.condition.VCIAddCredentialResponseEncryptionToRequest;
import net.openid.conformance.vci10issuer.condition.SerializeVCICredentialRequestObject;
import net.openid.conformance.vci10issuer.condition.VCIAddCompressionToCredentialRequestEncryption;
import net.openid.conformance.vci10issuer.condition.VCICheckCredentialResponseCompression;

@PublishTestModule(
	testName = "oid4vci-1_0-issuer-happy-flow",
	displayName = "OID4VCI 1.0: Issuer happy flow",
	summary = "This test case validates the standard credential issuance flow using an emulated wallet, as defined in the OpenID for Verifiable Credential Issuance (OpenID4VCI) specification. It begins by retrieving metadata from both the Credential Issuer and the OAuth 2.0 Authorization Server. An access token is obtained: with the authorization code grant through a Pushed Authorization Request (PAR), or with the pre-authorized code grant directly from the token endpoint. If the credential configuration requires key proofs, the test fetches a c_nonce from the Nonce Endpoint (if the issuer advertises one) and includes it in the proof. It then successfully requests a credential from the Credential Endpoint. The wallet also adds random unknown parameters to the authorization, token, credential and notification requests to verify that the issuer ignores unknown parameters as required by the specification.",
	profile = "OID4VCI-1_0"
)
public class VCIIssuerHappyFlow extends AbstractVCIIssuerTestModule {

	private boolean addCompressionToNextRequest;

	@Override
	protected void onPostAuthorizationFlowComplete() {

		if (isOpenId && !isSecondClient()) {
			callAndContinueOnFailure(EnsureIdTokenDoesNotContainNonRequestedClaims.class, Condition.ConditionResult.WARNING);
		}

		if (vciCredentialEncryption == VCICredentialEncryption.ENCRYPTED) {
			if (issuerAdvertisesDeflateResponseCompression()) {
				performCompressedEncryptionRequest();
			} else {
				eventLog.log(getName(), "Skipping credential request with DEFLATE compression - "
					+ "'credential_response_encryption.zip_values_supported' in the credential issuer metadata does not contain 'DEF'");
			}
		}

		super.onPostAuthorizationFlowComplete();
	}

	/**
	 * The unknown-properties check on the credential offer only runs in this module — see the
	 * no-op override point in AbstractVCIIssuerTestModule (issue #1885).
	 */
	@Override
	protected void checkForUnexpectedParametersInCredentialOffer() {
		callAndContinueOnFailure(CheckForUnexpectedParametersInCredentialOffer.class, ConditionResult.WARNING, "OID4VCI-1FINAL-4.1");
	}

	@Override
	protected ConditionSequence makeCreateAuthorizationRequestSteps(boolean usePkce) {
		return super.makeCreateAuthorizationRequestSteps(usePkce)
			.then(condition(AddRandomParameterToAuthorizationEndpointRequest.class)
				.requirements("OID4VCI-1FINAL-5.1.3"));
	}

	@Override
	protected void createAuthorizationCodeRequest() {
		super.createAuthorizationCodeRequest();
		addRandomFieldsToTokenEndpointRequest();
	}

	@Override
	protected void createPreAuthorizationCodeRequest() {
		super.createPreAuthorizationCodeRequest();
		addRandomFieldsToTokenEndpointRequest();
	}

	protected void addRandomFieldsToTokenEndpointRequest() {
		callAndStopOnFailure(
			new AddRandomFieldsToJsonObject("token endpoint request body", "token_endpoint_request_form_parameters"),
			"OID4VCI-1FINAL-6.1");
	}

	@Override
	protected ConditionSequence makeCreateCredentialRequestSteps() {
		ConditionSequence steps = super.makeCreateCredentialRequestSteps();
		// VCIAddCredentialResponseEncryptionToRequest is only added by the parent when encryption
		// is enabled; insertAfter would otherwise fail on the non-encrypted variant.
		if (vciCredentialEncryption == VCICredentialEncryption.ENCRYPTED) {
			steps = steps.insertAfter(VCIAddCredentialResponseEncryptionToRequest.class, new AbstractConditionSequence() {
				@Override
				public void evaluate() {
					if (addCompressionToNextRequest) {
						callAndStopOnFailure(VCIAddCompressionToCredentialRequestEncryption.class, "OID4VCI-1FINAL-8.2", "OID4VCI-1FINAL-12.2.4");
					}
				}
			});
		}
		return steps
			.replace(SerializeVCICredentialRequestObject.class, new AbstractConditionSequence() {
				@Override
				public void evaluate() {
					// Inject a random top-level unknown field so we can verify the issuer ignores it per
					// OID4VCI 1.0 §8.2 ("The Credential Issuer MUST ignore any unrecognized parameters").
					// We deliberately do not inject into nested objects: 'proofs' is required by §8.2 to
					// contain exactly one parameter (named as the proof type), and the §8.2 ignore-unknowns
					// clause does not explicitly extend to tightly-defined nested structures such as
					// 'credential_response_encryption'.
					callAndStopOnFailure(
						new AddRandomFieldsToJsonObject("credential request", "vci_credential_request_object"),
						"OID4VCI-1FINAL-8.2");
					callAndStopOnFailure(SerializeVCICredentialRequestObject.class, "OID4VCI-1FINAL-8.2");
				}
			});
	}

	@Override
	protected void createNotificationRequest() {
		super.createNotificationRequest();
		callAndStopOnFailure(
			new AddRandomFieldsToJsonObject("notification request body", "notification_request_body"),
			"OID4VCI-1FINAL-11.1");
		env.putString("resource_request_entity", env.getObject("notification_request_body").toString());
	}

	/**
	 * A wallet may only request a compression algorithm the issuer lists in
	 * credential_response_encryption.zip_values_supported; if the list is absent the issuer
	 * does not support response compression.
	 */
	protected boolean issuerAdvertisesDeflateResponseCompression() {
		JsonElement zipValues = env.getElementFromObject("vci",
			"credential_issuer_metadata.credential_response_encryption.zip_values_supported");
		return zipValues != null && zipValues.isJsonArray()
			&& zipValues.getAsJsonArray().contains(new JsonPrimitive("DEF"));
	}

	/**
	 * Makes a second credential request with encryption + DEFLATE compression (zip=DEF)
	 * to test that the issuer handles compression correctly. Only called when the issuer
	 * advertises DEF.
	 */
	protected void performCompressedEncryptionRequest() {
		eventLog.startBlock("Credential request with encryption and DEFLATE compression");

		addCompressionToNextRequest = true;
		refreshCredentialRequest();
		addCompressionToNextRequest = false;

		if (isDpop()) {
			requestProtectedResourceUsingDpop();
		} else {
			callAndStopOnFailure(CallProtectedResource.class, "OID4VCI-1FINAL-8");
		}

		call(exec().mapKey("endpoint_response", "resource_endpoint_response_full"));
		verifyCredentialIssuerCredentialResponse();

		callAndContinueOnFailure(VCICheckCredentialResponseCompression.class, ConditionResult.WARNING, "OID4VCI-1FINAL-8.2", "OID4VCI-1FINAL-12.2.4");

		call(exec().unmapKey("endpoint_response"));

		eventLog.endBlock();
	}
}
