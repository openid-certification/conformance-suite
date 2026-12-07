package net.openid.conformance.fapi2spfinal;

import com.google.gson.JsonObject;
import net.openid.conformance.condition.Condition.ConditionResult;
import net.openid.conformance.condition.as.AustraliaConnectIdEnsureRequestObjectSigningAlgIsPS256;
import net.openid.conformance.condition.as.CreateFapiInteractionIdIfNeeded;
import net.openid.conformance.condition.as.FAPIValidateRequestObjectExp;
import net.openid.conformance.condition.as.RECCoAddGrantIdToTokenEndpointResponse;
import net.openid.conformance.condition.as.RECCoAddMeterPointToAuthorizationDetailsInTokenResponse;
import net.openid.conformance.condition.as.RECCoEnsureClientAssertionJtiIsNew;
import net.openid.conformance.condition.as.RECCoEnsureClientAssertionSigningAlgIsPS256;
import net.openid.conformance.condition.as.RECCoEnsureFapiInteractionIdIsNew;
import net.openid.conformance.condition.as.RECCoEnsureRequestObjectContainsRequiredClaims;
import net.openid.conformance.condition.as.RECCoValidateRequestObjectLifetime;
import net.openid.conformance.condition.as.RECCoValidateTokenRequestResourceParameter;
import net.openid.conformance.condition.as.SetServerSigningAlgToPS256;
import net.openid.conformance.condition.as.ValidateFAPIInteractionIdInResourceRequest;
import net.openid.conformance.condition.rs.ClearAccessTokenFromRequest;
import net.openid.conformance.condition.rs.EnsureIncomingRequestMethodIsGet;
import net.openid.conformance.condition.rs.ExtractFapiInteractionIdHeader;
import net.openid.conformance.condition.rs.RECCoCreateEdhHalfHourlyDataResponse;
import net.openid.conformance.condition.rs.RECCoRsPathConstants;
import net.openid.conformance.sequence.AbstractConditionSequence;
import net.openid.conformance.sequence.ConditionSequence;
import net.openid.conformance.testmodule.TestModule.Status;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Profile behavior for RECCo (UK Retail Energy Code Company) smart meter data sharing client tests.
 *
 * <p>The client under test is an ATP (Accredited Third Party). The suite plays both the CCS
 * (authorization server) and the EDH (Energy Data Holder, resource server). The profile:
 * <ul>
 *   <li>requires mTLS everywhere and PS256 for request objects and client assertions;</li>
 *   <li>requires a new x-fapi-interaction-id on every PAR, token and EDH request;</li>
 *   <li>limits request object lifetime and requires its RECCo claims;</li>
 *   <li>requires exactly one {@code resource} parameter (an EDH from the authorization_details) at the token endpoint;</li>
 *   <li>returns a grant_id and the verified meter point in the token response;</li>
 *   <li>serves the EDH data endpoint in place of the generic accounts endpoint.</li>
 * </ul>
 * Client authentication, request method, sender constraint, response mode and authorization request
 * type are fixed by {@code @VariantNotApplicableWhen} on {@link AbstractFAPI2SPFinalClientTest}.
 *
 * <p>SPIKE: requirement references are placeholders until the RECCo Security Profile is published.
 */
public class RECCoClientProfileBehavior extends FAPI2ClientProfileBehavior {

	static final String RECCO_SP = "RECCO-SP-2.2";

	@Override
	public boolean requiresMtlsEverywhere() {
		return true;
	}

	@Override
	public boolean tokenEndpointRequiresIncomingRequest() {
		// the x-fapi-interaction-id checks read the raw request headers
		return true;
	}

	@Override
	public ConditionSequence addProfileSpecificServerConfiguration() {
		return new AbstractConditionSequence() {
			@Override
			public void evaluate() {
				callAndStopOnFailure(SetServerSigningAlgToPS256.class, RECCO_SP);
			}
		};
	}

	// --- EDH data endpoint (the suite plays the EDH as well as the CCS) ---

	@Override
	public void exposeProfileEndpoints() {
		module.exposeMtlsPath("edh_data_endpoint", RECCoRsPathConstants.RECCO_EDH_HALF_HOURLY_PATH);
	}

	@Override
	public boolean claimsHttpMtlsPath(String path) {
		return RECCoRsPathConstants.RECCO_EDH_HALF_HOURLY_PATH.equals(path);
	}

	@Override
	public Object handleProfileSpecificMtlsPath(String requestId, String path) {
		module.refuseIfStartingShutdown(path);
		module.doSetStatus(Status.RUNNING);

		module.doCall(module.doExec().startBlock("EDH data endpoint"));

		module.doCall(module.doExec().mapKey("token_endpoint_request", requestId));
		module.checkMtlsCertificate();
		module.doCall(module.doExec().unmapKey("token_endpoint_request"));

		module.doCall(module.doExec().mapKey("incoming_request", requestId));

		module.doCallAndContinueOnFailure(EnsureIncomingRequestMethodIsGet.class, ConditionResult.FAILURE);

		// checks the bound access token, then x-fapi-interaction-id (see extractFapiInteractionIdHeader)
		module.checkResourceEndpointRequest(false);

		module.doCallAndStopOnFailure(CreateFapiInteractionIdIfNeeded.class, "FAPI2-IMP-2.1.1");
		module.doCallAndStopOnFailure(RECCoCreateEdhHalfHourlyDataResponse.class);
		module.doCallAndStopOnFailure(ClearAccessTokenFromRequest.class);

		module.doCall(module.doExec().unmapKey("incoming_request").endBlock());

		JsonObject response = module.getEnv().getObject("edh_data_endpoint_response");
		JsonObject headerJson = module.getEnv().getObject("edh_data_endpoint_response_headers");

		module.resourceEndpointCallComplete();

		return new ResponseEntity<Object>(response, module.headersFromJson(headerJson), HttpStatus.OK);
	}

	// --- x-fapi-interaction-id: mandatory and new on every server-to-server request ---

	@Override
	public ConditionSequence extractFapiInteractionIdHeader() {
		// the module runs ValidateFAPIInteractionIdInResourceRequest after this
		return new AbstractConditionSequence() {
			@Override
			public void evaluate() {
				callAndContinueOnFailure(ExtractFapiInteractionIdHeader.class, ConditionResult.FAILURE, RECCO_SP, "FAPI2-IMP-2.1.1");
				call(condition(RECCoEnsureFapiInteractionIdIsNew.class)
					.skipIfStringMissing("fapi_interaction_id")
					.onSkip(ConditionResult.INFO)
					.onFail(ConditionResult.FAILURE)
					.requirements(RECCO_SP)
					.dontStopOnFailure());
			}
		};
	}

	@Override
	public ConditionSequence validateParRequestInteractionId() {
		return interactionIdSequence();
	}

	@Override
	public ConditionSequence validateTokenRequestInteractionId() {
		return interactionIdSequence();
	}

	private ConditionSequence interactionIdSequence() {
		return new AbstractConditionSequence() {
			@Override
			public void evaluate() {
				callAndContinueOnFailure(ExtractFapiInteractionIdHeader.class, ConditionResult.FAILURE, RECCO_SP, "FAPI2-IMP-2.1.1");
				callAndContinueOnFailure(ValidateFAPIInteractionIdInResourceRequest.class, ConditionResult.FAILURE, RECCO_SP, "FAPI2-IMP-2.1.1");
				call(condition(RECCoEnsureFapiInteractionIdIsNew.class)
					.skipIfStringMissing("fapi_interaction_id")
					.onSkip(ConditionResult.INFO)
					.onFail(ConditionResult.FAILURE)
					.requirements(RECCO_SP)
					.dontStopOnFailure());
			}
		};
	}

	// --- Client authentication ---

	@Override
	public ConditionSequence additionalClientAuthenticationChecks() {
		return new AbstractConditionSequence() {
			@Override
			public void evaluate() {
				callAndContinueOnFailure(RECCoEnsureClientAssertionSigningAlgIsPS256.class, ConditionResult.FAILURE, RECCO_SP);
				callAndContinueOnFailure(RECCoEnsureClientAssertionJtiIsNew.class, ConditionResult.FAILURE, RECCO_SP, "RFC7523-3");
			}
		};
	}

	// --- Request object ---

	@Override
	public ConditionSequence validateRequestObjectExpNbf() {
		return new AbstractConditionSequence() {
			@Override
			public void evaluate() {
				callAndStopOnFailure(AustraliaConnectIdEnsureRequestObjectSigningAlgIsPS256.class, RECCO_SP);
				callAndStopOnFailure(FAPIValidateRequestObjectExp.class, "RFC7519-4.1.4", "FAPI2-MS-ID1-5.3.1-4");
				callAndContinueOnFailure(RECCoValidateRequestObjectLifetime.class, ConditionResult.FAILURE, RECCO_SP);
			}
		};
	}

	@Override
	public ConditionSequence validateParRequestObject() {
		return new AbstractConditionSequence() {
			@Override
			public void evaluate() {
				callAndContinueOnFailure(RECCoEnsureRequestObjectContainsRequiredClaims.class, ConditionResult.FAILURE, RECCO_SP);
				// TODO RECCo: validate each authorization_details entry against the RECCo permission schema once published
			}
		};
	}

	// --- Token endpoint ---

	@Override
	public ConditionSequence validateAuthorizationCodeTokenRequest() {
		return new AbstractConditionSequence() {
			@Override
			public void evaluate() {
				callAndContinueOnFailure(RECCoValidateTokenRequestResourceParameter.class, ConditionResult.FAILURE, RECCO_SP, "RFC8707-2");
			}
		};
	}

	@Override
	public ConditionSequence customizeTokenEndpointResponse() {
		return new AbstractConditionSequence() {
			@Override
			public void evaluate() {
				callAndStopOnFailure(RECCoAddGrantIdToTokenEndpointResponse.class, RECCO_SP);
				callAndStopOnFailure(RECCoAddMeterPointToAuthorizationDetailsInTokenResponse.class, RECCO_SP);
			}
		};
	}
}
