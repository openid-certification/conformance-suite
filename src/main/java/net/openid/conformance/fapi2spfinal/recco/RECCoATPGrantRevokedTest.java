package net.openid.conformance.fapi2spfinal.recco;

import com.google.gson.JsonObject;
import net.openid.conformance.condition.as.RECCoAddGrantIdToTokenEndpointResponse;
import net.openid.conformance.fapi2spfinal.FAPI2SPFinalClientTestHappyPath;
import net.openid.conformance.openid.ssf.RECCoSsfEvents;
import net.openid.conformance.openid.ssf.SsfEvent;
import net.openid.conformance.openid.ssf.SsfSubjectIdentifiers;
import net.openid.conformance.openid.ssf.capability.SsfTransmitterCapability;
import net.openid.conformance.openid.ssf.capability.SsfTransmitterListener;
import net.openid.conformance.openid.ssf.capability.SsfTransmitterSettings;
import net.openid.conformance.openid.ssf.conditions.events.OIDSSFSecurityEvent;
import net.openid.conformance.testmodule.PublishTestModule;
import net.openid.conformance.testmodule.TestFailureException;
import net.openid.conformance.testmodule.endpoint.Channel;
import net.openid.conformance.testmodule.endpoint.EndpointRequest;
import net.openid.conformance.variant.FAPI2FinalOPProfile;
import net.openid.conformance.variant.VariantNotApplicable;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * RECCo ATP-7 (grant revoked). The suite plays the whole CCS in one module: the FAPI 2.0
 * authorization server this class inherits, and the SSF transmitter mounted into it as a
 * capability. Both share one issuer and one key set.
 *
 * <p>SPIKE: shows that the two emulations compose. Open points are marked in the summary.
 */
@PublishTestModule(
	testName = "recco-atp-grant-revoked",
	displayName = "RECCo: ATP stops using a grant after a grant-revoked event (alpha - spike)",
	summary = "Ensure the ATP receives a Permission Revocation Notification over its shared signals stream and stops using the grant. " +
		"The suite plays the CCS authorization server, the CCS shared signals transmitter and the EDH.\n" +
		"• Expect the ATP to read the transmitter configuration at the ssf_configuration_url shown by the suite\n" +
		"• Expect the ATP to create a stream with push delivery over mTLS - Validate the client certificate and the stream request\n" +
		"• Expect the ATP to request verification - Push a verification event and validate the ATP acknowledges it with 202\n" +
		"• Expect the ATP to complete the RECCo authorisation flow and call the EDH data endpoint, as in the ATP happy path\n" +
		"• Push a grant-revoked event for the grant_id issued in the token response - Validate the ATP acknowledges it with 202\n" +
		"• Validate the ATP makes no refresh token request and no EDH data call for the grant during the wait time\n" +
		"Spike limitations: the stream must exist before the EDH data call; whether an unexpired access token may still be used after the event is an open question with RECCo.",
	profile = "RECCo",
	configurationFields = {
		"server.jwks",
		"client.client_id",
		"client.scope",
		"client.redirect_uri",
		"client.certificate",
		"client.jwks",
		"ssf.stream.audience",
		"waitTimeoutSeconds"
	}
)
@VariantNotApplicable(parameter = FAPI2FinalOPProfile.class, values = {
	"plain_fapi", "consumerdataright_au", "openbanking_brazil", "connectid_au", "cbuae", "openbanking_chile",
	"ksa", "fapi_client_credentials_grant", "vci", "vci_haip"
})
public class RECCoATPGrantRevokedTest extends FAPI2SPFinalClientTestHappyPath implements SsfTransmitterListener {

	private SsfTransmitterCapability ssfTransmitter;

	/** The jti of the grant-revoked SET once it has been queued. */
	private volatile String grantRevokedJti;

	/** Set when the ATP has acknowledged the grant-revoked SET. */
	private volatile boolean grantRevocationAcknowledged;

	protected synchronized SsfTransmitterCapability ssfTransmitter() {
		if (ssfTransmitter == null) {
			ssfTransmitter = new SsfTransmitterCapability(capabilityHost(), this::ssfTransmitterSettings,
				this::authorizeStreamManagementRequest, this);
		}
		return ssfTransmitter;
	}

	/**
	 * The CCS is one party: the transmitter uses the authorization server's issuer and key set,
	 * and serves stream management on the mTLS host.
	 */
	protected SsfTransmitterSettings ssfTransmitterSettings() {
		return new SsfTransmitterSettings(
			env.getString("issuer"),
			env.getString("server", "jwks_uri"),
			env.getString("base_mtls_url").replaceAll("/+$", ""),
			RECCoSsfEvents.EVENT_TYPES,
			"urn:ietf:rfc:8705",
			"ALL");
	}

	/**
	 * RECCo authorizes stream management by the client certificate alone: the request has to
	 * arrive on the mTLS host with the certificate registered for the ATP.
	 */
	protected void authorizeStreamManagementRequest(EndpointRequest request) {
		if (request.channel() != Channel.MTLS) {
			throw new TestFailureException(getId(), "The shared signals stream endpoints must be called over an mTLS secured connection, " +
				"using the endpoints published in the transmitter configuration.");
		}
		call(exec().mapKey("token_endpoint_request", request.requestId()));
		checkMtlsCertificate();
		call(exec().unmapKey("token_endpoint_request"));
	}

	@Override
	protected void onConfigurationCompleted() {
		super.onConfigurationCompleted();
		ssfTransmitter().configure();
	}

	@Override
	protected List<Object> endpointHandlers() {
		List<Object> handlers = super.endpointHandlers();
		handlers.add(ssfTransmitter());
		return handlers;
	}

	/**
	 * The first EDH data call proves the ATP holds a working grant, so this is where the CCS
	 * revokes it. A data call after the ATP acknowledged the revocation fails the test.
	 */
	@Override
	protected void resourceEndpointCallComplete() {
		if (grantRevocationAcknowledged) {
			throw new TestFailureException(getId(), "The ATP called the EDH data endpoint after it acknowledged the grant-revoked event for this grant.");
		}
		if (grantRevokedJti == null) {
			String streamId = ssfTransmitter().streamId().orElseThrow(() -> new TestFailureException(getId(),
				"The ATP has not created a shared signals stream. Create and verify the stream at the transmitter " +
				"found via ssf_configuration_url before requesting a permission."));

			JsonObject grant = new JsonObject();
			grant.addProperty("format", SsfSubjectIdentifiers.FORMAT_OPAQUE);
			grant.addProperty("id", env.getString(RECCoAddGrantIdToTokenEndpointResponse.GRANT_ID_KEY));

			SsfEvent grantRevoked = new SsfEvent(RECCoSsfEvents.GRANT_REVOKED_EVENT_TYPE, Map.of(
				"event_timestamp", Instant.now().getEpochSecond(),
				"revocation_reason", "Consumer no longer wants to share their data"), Set.of());

			grantRevokedJti = ssfTransmitter().sendEvent(streamId, grant, grantRevoked);
		}
		setStatus(Status.WAITING);
	}

	@Override
	@SuppressWarnings("FutureReturnValueIgnored")
	public void onEventAcknowledged(String streamId, OIDSSFSecurityEvent event) {
		if (!event.jti().equals(grantRevokedJti)) {
			return;
		}
		grantRevocationAcknowledged = true;
		eventLog.log(getName(), "The ATP acknowledged the grant-revoked event. Waiting " + waitTimeoutSeconds
			+ " seconds to see that it makes no further use of the grant. "
			+ "The wait can be adjusted by setting waitTimeoutSeconds in the configuration.");
		getTestExecutionManager().scheduleInBackground(() -> {
			setStatus(Status.RUNNING);
			fireTestFinished();
			return "done";
		}, waitTimeoutSeconds, TimeUnit.SECONDS);
	}

	@Override
	public void onEventNotAcknowledged(String streamId, OIDSSFSecurityEvent event) {
		if (event.jti().equals(grantRevokedJti)) {
			// the missing 202 has been logged as a failure by the transmitter
			fireTestFinished();
		}
	}

	@Override
	protected Object tokenEndpoint(String requestId) {
		if (grantRevocationAcknowledged
			&& "refresh_token".equals(env.getString(requestId, "body_form_params.grant_type"))) {
			throw new TestFailureException(getId(), "The ATP sent a refresh token request after it acknowledged the grant-revoked event for this grant.");
		}
		return super.tokenEndpoint(requestId);
	}
}
