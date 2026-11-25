package net.openid.conformance.condition.client;

import com.google.gson.JsonObject;
import net.openid.conformance.condition.Condition.ConditionResult;
import net.openid.conformance.condition.ConditionError;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.testmodule.Environment;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
public class ExtractClientMTLSCertificateSubjectDn_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private ExtractClientMTLSCertificateSubjectDn cond;

	@BeforeEach
	public void setUp() {
		cond = new ExtractClientMTLSCertificateSubjectDn();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
	}

	private static String selfSignedCertificate(String subject) throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
		generator.initialize(256);
		KeyPair keyPair = generator.generateKeyPair();
		X500Name name = new X500Name(subject);
		Instant now = Instant.now();
		JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(name, BigInteger.ONE,
			Date.from(now), Date.from(now.plus(1, ChronoUnit.DAYS)), name, keyPair.getPublic());
		ContentSigner signer = new JcaContentSignerBuilder("SHA256withECDSA").build(keyPair.getPrivate());
		return Base64.getEncoder().encodeToString(builder.build(signer).getEncoded());
	}

	private void putCertificate(String cert) {
		JsonObject mtls = new JsonObject();
		mtls.addProperty("cert", cert);
		env.putObject("mutual_tls_authentication", mtls);
	}

	@Test
	public void testEvaluate_subjectWithoutBrazilAttributes() throws Exception {
		putCertificate(selfSignedCertificate("C=CL,O=Example Bank,CN=client.example.cl"));

		cond.execute(env);

		assertThat(env.getString("certificate_subject", "subjectdn")).isEqualTo("CN=client.example.cl,O=Example Bank,C=CL");
	}

	@Test
	public void testEvaluate_missingCertificate() {
		env.putObject("mutual_tls_authentication", new JsonObject());

		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	public void testEvaluate_invalidCertificate() {
		putCertificate("bm90IGEgY2VydGlmaWNhdGU=");

		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
