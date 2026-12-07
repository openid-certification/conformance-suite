package net.openid.conformance.fapi2spfinal.recco;

import net.openid.conformance.fapi2spfinal.FAPI2SPFinalClientTestHappyPath;
import net.openid.conformance.testmodule.PublishTestModule;
import net.openid.conformance.variant.FAPI2FinalOPProfile;
import net.openid.conformance.variant.VariantNotApplicable;

/**
 * RECCo ATP-1. The RECCo-specific behaviour lives in AbstractFAPI2SPFinalClientTest under the 'recco'
 * profile, so the generic FAPI2 client tests also apply it; this module only gives the happy path its
 * RECCo summary.
 */
@PublishTestModule(
	testName = "recco-atp-happy-path",
	displayName = "RECCo: ATP happy path (alpha - spike)",
	summary = "Ensure the ATP completes the RECCo authorisation flow and calls the EDH data endpoint as the Security Profile requires. " +
		"For this test, the ATP points its app at the discoveryUrl and edh_data_endpoint shown by the suite. The suite approves the authorisation at once, with no consent screen.\n" +
		"• Expect the ATP to call the GET .well-known/openid-configuration endpoint\n" +
		"• Expect the ATP to call the POST PAR endpoint over mTLS with private_key_jwt client authentication - Validate the client_assertion is signed with PS256, its aud is the suite's issuer and its jti is new\n" +
		"• Validate the request object is signed with PS256 and carries response_type, client_id, redirect_uri, scope, state, code_challenge, code_challenge_method as S256 and authorization_details\n" +
		"• Validate the request object aud is the suite's issuer, exp is no more than 10 minutes after nbf, and nbf is no more than 10 minutes in the past\n" +
		"• Validate each authorization_details entry has a type listed in authorization_details_types_supported (validation against the RECCo permission schema is pending its publication)\n" +
		"• Return 201 with a request_uri\n" +
		"• Expect the ATP to redirect the user to the authorization endpoint with only client_id and request_uri\n" +
		"• Redirect back to the ATP at once with code, state and iss\n" +
		"• Expect the ATP to call the POST token endpoint over mTLS with grant_type authorization_code, private_key_jwt client authentication, the code_verifier and exactly one resource parameter, matching an edh_server_id in its authorization_details\n" +
		"• Return 200 with an access token bound to the ATP's certificate, a refresh token, a grant_id, an ID token where the client type is OpenID Connect, and the authorization_details as granted, carrying a meter point set by the suite in verified_MPAN\n" +
		"• Expect the ATP to call the GET EDH data endpoint the suite serves over mTLS with the access token in the Authorization header\n" +
		"• Validate every server-to-server request from the ATP carries an x-fapi-interaction-id header with a new UUID\n" +
		"• Return 200 with data for the permission",
	profile = "RECCo",
	configurationFields = {
		"server.jwks",
		"client.client_id",
		"client.scope",
		"client.redirect_uri",
		"client.certificate",
		"client.jwks",
		"waitTimeoutSeconds"
	}
)
@VariantNotApplicable(parameter = FAPI2FinalOPProfile.class, values = {
	"plain_fapi", "consumerdataright_au", "openbanking_brazil", "connectid_au", "cbuae", "openbanking_chile",
	"ksa", "fapi_client_credentials_grant", "vci", "vci_haip"
})
public class RECCoATPHappyPathTest extends FAPI2SPFinalClientTestHappyPath {
}
