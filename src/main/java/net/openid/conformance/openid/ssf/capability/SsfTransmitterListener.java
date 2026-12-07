package net.openid.conformance.openid.ssf.capability;

import net.openid.conformance.openid.ssf.conditions.events.OIDSSFSecurityEvent;

/**
 * What the emulated SSF transmitter tells its host. The host decides what any of it means for the
 * outcome of the test. Callbacks run while the test lock is held.
 */
public interface SsfTransmitterListener {

	default void onStreamCreated(String streamId) {
	}

	default void onStreamDeleted(String streamId) {
	}

	/** The receiver acknowledged a pushed SET with a 2xx response. */
	default void onEventAcknowledged(String streamId, OIDSSFSecurityEvent event) {
	}

	/** A pushed SET was answered with an error, or not answered at all. */
	default void onEventNotAcknowledged(String streamId, OIDSSFSecurityEvent event) {
	}
}
