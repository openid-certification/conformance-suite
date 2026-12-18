package net.openid.conformance.vci10issuer.condition;

import com.google.gson.JsonArray;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;

/**
 * Requires the token response to have returned credential_identifiers for the credential
 * configuration the test is requesting. Only meaningful when the authorization request carried
 * authorization_details, as only then does the token response have to return them.
 */
public class VCIEnsureCredentialIdentifiersReturnedInTokenResponse extends AbstractCondition {

	@Override
	@PreEnvironment(required = "client", strings = "vci_credential_configuration_id")
	public Environment evaluate(Environment env) {

		String credentialConfigurationId = env.getString("vci_credential_configuration_id");
		JsonArray credentialIdentifiers =
			VCIExtractCredentialIdentifiersFromTokenEndpointResponse.getRecordedCredentialIdentifiers(env);

		if (credentialIdentifiers == null || credentialIdentifiers.isEmpty()) {
			throw error("The authorization request contained authorization_details for the credential configuration, "
					+ "but the token response did not return authorization_details with credential_identifiers for it. "
					+ "Without a credential identifier issued by the server, a credential request using an unknown "
					+ "credential_identifier cannot be tested.",
				args("credential_configuration_id", credentialConfigurationId,
					"token_endpoint_response", env.getObject("token_endpoint_response")));
		}

		logSuccess("Token response returned credential_identifiers for the credential configuration",
			args("credential_configuration_id", credentialConfigurationId,
				"credential_identifiers", credentialIdentifiers));
		return env;
	}
}
