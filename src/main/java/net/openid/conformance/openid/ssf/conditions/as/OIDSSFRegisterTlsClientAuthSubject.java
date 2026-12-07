package net.openid.conformance.openid.ssf.conditions.as;

import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Registers the certificate subject the receiver under test authenticates with at the emulated
 * token endpoint when using mutual-TLS client authentication (RFC 8705 2.1.2): copies the one
 * {@code tls_client_auth_*} value from the test configuration into the {@code client} object,
 * where {@link net.openid.conformance.condition.as.ValidateClientCertificateForTlsClientAuth}
 * reads it. RFC 8705 2.1.2 has a client use exactly one of these metadata parameters.
 */
public class OIDSSFRegisterTlsClientAuthSubject extends AbstractCondition {

	public static final List<String> SUBJECT_FIELDS = List.of(
		"tls_client_auth_subject_dn",
		"tls_client_auth_san_dns",
		"tls_client_auth_san_uri",
		"tls_client_auth_san_ip",
		"tls_client_auth_san_email");

	@Override
	@PreEnvironment(required = {"config", "client"})
	public Environment evaluate(Environment env) {

		Map<String, String> configured = new LinkedHashMap<>();
		for (String field : SUBJECT_FIELDS) {
			String value = env.getString("config", "client." + field);
			if (value != null && !value.isBlank()) {
				configured.put(field, value);
			}
		}

		if (configured.size() != 1) {
			throw error("Exactly one of the fields in the 'tls_client_auth configuration' section must be set in the test configuration: "
					+ "it names the subject of the TLS client certificate the receiver presents at the token endpoint",
				args("configured", configured, "fields", SUBJECT_FIELDS));
		}

		JsonObject client = env.getObject("client");
		configured.forEach(client::addProperty);

		logSuccess("Registered the certificate subject expected for mutual-TLS client authentication", args("subject", configured));
		return env;
	}
}
