package net.openid.conformance.vci10issuer.condition;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

/**
 * Checks that the issuer applied DEFLATE compression to the encrypted credential response.
 *
 * Callers must only use this after a credential request that included "zip": "DEF", which in
 * turn is only sent when the issuer metadata lists "DEF" in
 * credential_response_encryption.zip_values_supported.
 *
 * @see <a href="https://openid.net/specs/openid-4-verifiable-credential-issuance-1_0.html#section-8.2">OID4VCI Section 8.2 - Credential Request</a>
 */
public class VCICheckCredentialResponseCompression extends AbstractCondition {

	@Override
	@PreEnvironment(required = "credential_response_jwe")
	public Environment evaluate(Environment env) {

		JsonObject jweHeader = (JsonObject) env.getElementFromObject("credential_response_jwe", "jwe_header");
		JsonElement zipEl = jweHeader.get("zip");

		if (zipEl == null) {
			throw error("The credential issuer metadata lists DEF in zip_values_supported and the credential "
					+ "request asked for zip=DEF, but the encrypted credential response was not compressed",
				args("jwe_header", jweHeader));
		}

		if (!zipEl.isJsonPrimitive() || !"DEF".equals(OIDFJSON.getString(zipEl))) {
			throw error("The encrypted credential response uses a different compression algorithm than the "
					+ "one requested",
				args("expected", "DEF", "actual", zipEl, "jwe_header", jweHeader));
		}

		logSuccess("Issuer applied the requested compression to the encrypted credential response",
			args("zip", "DEF", "jwe_header", jweHeader));

		return env;
	}
}
