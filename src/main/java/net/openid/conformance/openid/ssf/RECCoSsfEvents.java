package net.openid.conformance.openid.ssf;

import java.util.List;

/**
 * Event types of the RECCo Consumer Consent Service, as given in the CCS Energy Market Data
 * Specification consultation draft (data items DICCS103, DICCS106 and DICCS108). The subject of
 * each event is the grant: {@code sub_id} has format {@code opaque} and the grant id as its id.
 *
 * <p>SPIKE: taken from a v0.1 consultation draft.
 */
public final class RECCoSsfEvents {

	public static final String GRANT_REVOKED_EVENT_TYPE = "https://schemas.recco.com/secevent/grant-revoked";

	public static final String GRANT_QUERIED_EVENT_TYPE = "https://schemas.recco.com/secevent/grant-queried";

	public static final String PERMISSION_VERIFICATION_REQUIRED_EVENT_TYPE = "https://schemas.recco.com/secevent/permission-verification-required";

	public static final List<String> EVENT_TYPES = List.of(
		GRANT_REVOKED_EVENT_TYPE,
		GRANT_QUERIED_EVENT_TYPE,
		PERMISSION_VERIFICATION_REQUIRED_EVENT_TYPE);

	private RECCoSsfEvents() {
	}
}
