package net.openid.conformance.vci10wallet.condition;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.vci10issuer.condition.VciErrorCode;
import net.openid.conformance.vci10issuer.util.VCICredentialErrorResponseUtil;

/**
 * Checks that an encrypted credential request is only compressed with an algorithm the issuer
 * metadata lists in {@code credential_request_encryption.zip_values_supported}. If the
 * metadata does not contain that list, the request must not be compressed.
 *
 * @see <a href="https://openid.net/specs/openid-4-verifiable-credential-issuance-1_0.html#section-12.2.4">OID4VCI Section 12.2.4 - Credential Issuer Metadata Parameters</a>
 */
public class VCIEnsureCredentialRequestCompressionIsAdvertised extends AbstractCondition {

	@Override
	@PreEnvironment(required = {"credential_request_jwe", "credential_issuer_metadata"})
	public Environment evaluate(Environment env) {

		JsonObject jweHeader = (JsonObject) env.getElementFromObject("credential_request_jwe", "jwe_header");
		JsonElement zipEl = jweHeader.get("zip");

		if (zipEl == null) {
			logSuccess("Encrypted credential request is not compressed", args("jwe_header", jweHeader));
			return env;
		}

		JsonElement zipValuesSupported = env.getElementFromObject("credential_issuer_metadata",
			"credential_request_encryption.zip_values_supported");

		if (zipValuesSupported == null || !zipValuesSupported.isJsonArray()
			|| !zipValuesSupported.getAsJsonArray().contains(zipEl)) {
			String errorDescription = "The encrypted credential request uses a compression algorithm ('zip' JWE header) that is "
				+ "not listed in credential_request_encryption.zip_values_supported in the credential issuer metadata";
			VCICredentialErrorResponseUtil.updateCredentialErrorResponseInEnv(env, VciErrorCode.INVALID_CREDENTIAL_REQUEST, errorDescription);
			throw error(errorDescription,
				args("zip", zipEl, "zip_values_supported", zipValuesSupported, "jwe_header", jweHeader));
		}

		logSuccess("Encrypted credential request uses a compression algorithm listed in the credential issuer metadata",
			args("zip", zipEl, "zip_values_supported", zipValuesSupported));

		return env;
	}
}
