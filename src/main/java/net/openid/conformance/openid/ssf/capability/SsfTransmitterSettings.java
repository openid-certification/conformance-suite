package net.openid.conformance.openid.ssf.capability;

import java.util.List;

/**
 * How a host wants the emulated SSF transmitter to present itself. A stand-alone SSF module would
 * fill this from its variants; a host that fixes the behaviour (a profile) passes constants.
 *
 * @param issuer the transmitter's issuer, which is also the {@code iss} of every SET
 * @param jwksUri where the receiver finds the keys the SETs are signed with
 * @param endpointBaseUrl base URL of the stream management endpoints, without trailing slash
 * @param eventsSupported event types offered to the receiver, besides stream verification
 * @param authorizationSchemeUrn the {@code spec_urn} advertised in {@code authorization_schemes}
 * @param defaultSubjects the {@code default_subjects} value to advertise, or null to omit it
 */
public record SsfTransmitterSettings(
	String issuer,
	String jwksUri,
	String endpointBaseUrl,
	List<String> eventsSupported,
	String authorizationSchemeUrn,
	String defaultSubjects) {
}
