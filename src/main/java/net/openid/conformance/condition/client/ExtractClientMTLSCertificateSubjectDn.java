package net.openid.conformance.condition.client;

import com.google.common.base.Strings;
import com.google.gson.JsonObject;
import com.nimbusds.jose.crypto.bc.BouncyCastleProviderSingleton;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;

import java.io.ByteArrayInputStream;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Base64;

/**
 * Puts the subject DN of the client's MTLS certificate in certificate_subject.subjectdn, for the
 * tls_client_auth_subject_dn of a registration request. Unlike FAPIBrazilExtractClientMTLSCertificateSubject
 * it places no requirement on the attributes of the subject.
 */
public class ExtractClientMTLSCertificateSubjectDn extends AbstractCondition {

	@Override
	@PreEnvironment(required = "mutual_tls_authentication")
	@PostEnvironment(required = "certificate_subject")
	public Environment evaluate(Environment env) {
		String certString = env.getString("mutual_tls_authentication", "cert");
		if (Strings.isNullOrEmpty(certString)) {
			throw error("Couldn't find TLS client certificate for MTLS");
		}

		X509Certificate certificate;
		try {
			CertificateFactory certFactory = CertificateFactory.getInstance("X.509", BouncyCastleProviderSingleton.getInstance());
			byte[] decodedCert = Base64.getDecoder().decode(certString);
			certificate = (X509Certificate) certFactory.generateCertificate(new ByteArrayInputStream(decodedCert));
		} catch (CertificateException | IllegalArgumentException e) {
			throw error("Couldn't parse the TLS client certificate", e, args("cert", certString));
		}

		// RFC 2253 output, the string representation tls_client_auth_subject_dn uses (RFC 8705 section 2.1.2)
		String subjectDn = certificate.getSubjectX500Principal().getName();

		JsonObject certificateSubject = new JsonObject();
		certificateSubject.addProperty("subjectdn", subjectDn);
		env.putObject("certificate_subject", certificateSubject);

		logSuccess("Extracted subject DN from MTLS certificate", certificateSubject);
		return env;
	}
}
