package net.openid.conformance.fapi2spfinal;

import net.openid.conformance.condition.Condition;
import net.openid.conformance.condition.client.AddApplicationTypeWebToDynamicRegistrationRequest;
import net.openid.conformance.condition.client.AddAuthorizationCodeGrantTypeToDynamicRegistrationRequest;
import net.openid.conformance.condition.client.AddClientNameToDynamicRegistrationRequest;
import net.openid.conformance.condition.client.AddContactsToDynamicRegistrationRequest;
import net.openid.conformance.condition.client.AddFormBasedClientSecretToRequest;
import net.openid.conformance.condition.client.AddRefreshTokenGrantTypeToDynamicRegistrationRequest;
import net.openid.conformance.condition.client.AddScopeToDynamicRegistrationRequest;
import net.openid.conformance.condition.client.BuildRequestObjectByReferenceRedirectToAuthorizationEndpointWithoutDuplicates;
import net.openid.conformance.condition.client.BuildRequestObjectByReferenceRedirectToAuthorizationEndpointWithoutDuplicatesReorderedParams;
import net.openid.conformance.condition.client.CMFChileCallDirectorySoftwareStatementEndpointWithBearerToken;
import net.openid.conformance.condition.client.ExtractClientMTLSCertificateSubjectDn;
import net.openid.conformance.condition.client.ExtractDirectoryClientSecret;
import net.openid.conformance.condition.client.ExtractDirectoryConfiguration;
import net.openid.conformance.sequence.AbstractConditionSequence;
import net.openid.conformance.sequence.ConditionSequence;

import java.util.function.Supplier;

/**
 * Profile behavior for Chile Open Finance.
 * Differs from plain FAPI in requiring mTLS everywhere, in sending only client_id and request_uri to the
 * authorization endpoint after PAR, and in obtaining the software statement for dynamic client
 * registration from the CMF Directorio.
 */
public class OpenBankingChileProfileBehavior extends FAPI2ProfileBehavior {

	@Override
	public boolean requiresMtlsEverywhere() {
		return true;
	}

	/**
	 * FAPI2-SP-FINAL-5.3.3.2-6: after PAR the client sends only client_id and request_uri to the
	 * authorization endpoint, so response_type, scope and redirect_uri are not repeated outside the
	 * request object.
	 */
	@Override
	public Class<? extends Condition> getBuildRequestObjectByReferenceRedirectCondition(boolean reorderParameters) {
		return reorderParameters
			? BuildRequestObjectByReferenceRedirectToAuthorizationEndpointWithoutDuplicatesReorderedParams.class
			: BuildRequestObjectByReferenceRedirectToAuthorizationEndpointWithoutDuplicates.class;
	}

	@Override
	public Supplier<? extends ConditionSequence> getDirectoryConfigurationSteps() {
		return DirectoryConfigurationSteps::new;
	}

	@Override
	public Supplier<? extends ConditionSequence> getDirectoryTokenRequestSteps() {
		return DirectoryTokenRequestSteps::new;
	}

	@Override
	public Supplier<? extends ConditionSequence> getSoftwareStatementRequestSteps() {
		return SoftwareStatementRequestSteps::new;
	}

	@Override
	public Supplier<? extends ConditionSequence> getDynamicRegistrationRequestSteps() {
		return DynamicRegistrationRequestSteps::new;
	}

	@Override
	public String[] dcrJwksUriRequirements() {
		return new String[] { "CMF-DCR-5-3", "CMF-DCR-6" };
	}

	@Override
	public String[] dcrRedirectUriInSsaRequirements() {
		return new String[] { "CMF-DCR-5-3" };
	}

	@Override
	public String[] dcrRedirectUriRequiredRequirements() {
		return new String[] { "CMF-DCR-6" };
	}

	@Override
	public String[] dcrClientManagementRequirements() {
		return new String[] { "CMF-DCR-1" };
	}

	public static class DirectoryConfigurationSteps extends AbstractConditionSequence {
		@Override
		public void evaluate() {
			callAndStopOnFailure(ExtractDirectoryConfiguration.class);
			callAndStopOnFailure(ExtractDirectoryClientSecret.class);
			// Chile mandates tls_client_auth, so the registration request carries the subject of this certificate
			callAndStopOnFailure(ExtractClientMTLSCertificateSubjectDn.class);
		}
	}

	/**
	 * The CMF Directorio authenticates the suite with the directory client secret (client_secret_post).
	 */
	public static class DirectoryTokenRequestSteps extends AbstractConditionSequence {
		@Override
		public void evaluate() {
			callAndStopOnFailure(AddFormBasedClientSecretToRequest.class);
		}
	}

	public static class SoftwareStatementRequestSteps extends AbstractConditionSequence {
		@Override
		public void evaluate() {
			callAndStopOnFailure(CMFChileCallDirectorySoftwareStatementEndpointWithBearerToken.class);
		}
	}

	/**
	 * CMF DCR section 6: grant_types limited to authorization_code and refresh_token, and scope,
	 * application_type, client_name and contacts are mandatory.
	 */
	public static class DynamicRegistrationRequestSteps extends AbstractConditionSequence {
		@Override
		public void evaluate() {
			callAndStopOnFailure(AddAuthorizationCodeGrantTypeToDynamicRegistrationRequest.class, "CMF-DCR-6");
			callAndStopOnFailure(AddRefreshTokenGrantTypeToDynamicRegistrationRequest.class, "CMF-DCR-6");
			callAndStopOnFailure(AddScopeToDynamicRegistrationRequest.class, "CMF-DCR-6");
			callAndStopOnFailure(AddApplicationTypeWebToDynamicRegistrationRequest.class, "CMF-DCR-6");
			callAndStopOnFailure(AddClientNameToDynamicRegistrationRequest.class, "CMF-DCR-6");
			callAndStopOnFailure(AddContactsToDynamicRegistrationRequest.class, "CMF-DCR-6");
		}
	}
}
