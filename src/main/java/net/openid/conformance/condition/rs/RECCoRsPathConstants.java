package net.openid.conformance.condition.rs;

/**
 * Paths the suite serves when it plays the RECCo Energy Data Holder (EDH) in RP (ATP) tests.
 *
 * SPIKE: the EDH data API has not been published yet; the path below is the example given in the
 * RECCo test scenarios (ATP-1) and must be replaced once the EDH API specification is available.
 */
public class RECCoRsPathConstants {
	public static final String RECCO_EDH_HALF_HOURLY_PATH = "metering-data/v1/half-hourly";

	/**
	 * SPIKE: placeholder meter point the suite (playing the CCS) puts into the granted
	 * authorization_details. Not a real MPAN.
	 */
	public static final String RECCO_TEST_MPAN = "1200000000001";
}
