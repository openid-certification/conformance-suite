package net.openid.conformance.vci10wallet.condition;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.openid.conformance.condition.Condition;
import net.openid.conformance.condition.ConditionError;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
class VCIEnsureCredentialRequestCompressionIsAdvertised_UnitTest {

	private VCIEnsureCredentialRequestCompressionIsAdvertised cond;

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private Environment env;

	@BeforeEach
	void setUp() {
		cond = new VCIEnsureCredentialRequestCompressionIsAdvertised();
		cond.setProperties("UNIT-TEST", eventLog, Condition.ConditionResult.FAILURE);
		env = new Environment();
	}

	private void putJweHeader(String headerJson) {
		JsonObject jwe = new JsonObject();
		jwe.add("jwe_header", JsonParser.parseString(headerJson));
		env.putObject("credential_request_jwe", jwe);
	}

	private void putRequestEncryptionMetadata(String requestEncryptionJson) {
		JsonObject metadata = new JsonObject();
		metadata.add("credential_request_encryption", JsonParser.parseString(requestEncryptionJson));
		env.putObject("credential_issuer_metadata", metadata);
	}

	private void assertRejectedWithInvalidCredentialRequest() {
		assertThrows(ConditionError.class, () -> cond.execute(env));
		assertEquals("invalid_credential_request",
			OIDFJSON.getString(env.getElementFromObject("vci", "credential_error_response.body.error")));
	}

	@Test
	void passesWhenRequestIsNotCompressed() {
		putRequestEncryptionMetadata("""
			{"enc_values_supported": ["A256GCM"], "encryption_required": false}
			""");
		putJweHeader("""
			{"alg": "ECDH-ES", "enc": "A256GCM"}
			""");

		assertDoesNotThrow(() -> cond.execute(env));
		assertNull(env.getElementFromObject("vci", "credential_error_response"));
	}

	@Test
	void passesWhenCompressionAlgorithmIsAdvertised() {
		putRequestEncryptionMetadata("""
			{"enc_values_supported": ["A256GCM"], "zip_values_supported": ["DEF"], "encryption_required": false}
			""");
		putJweHeader("""
			{"alg": "ECDH-ES", "enc": "A256GCM", "zip": "DEF"}
			""");

		assertDoesNotThrow(() -> cond.execute(env));
		assertNull(env.getElementFromObject("vci", "credential_error_response"));
	}

	@Test
	void failsWhenRequestIsCompressedButMetadataAdvertisesNoCompression() {
		putRequestEncryptionMetadata("""
			{"enc_values_supported": ["A256GCM"], "encryption_required": false}
			""");
		putJweHeader("""
			{"alg": "ECDH-ES", "enc": "A256GCM", "zip": "DEF"}
			""");

		assertRejectedWithInvalidCredentialRequest();
	}

	@Test
	void failsWhenCompressionAlgorithmIsNotInAdvertisedList() {
		putRequestEncryptionMetadata("""
			{"enc_values_supported": ["A256GCM"], "zip_values_supported": ["GZIP"], "encryption_required": false}
			""");
		putJweHeader("""
			{"alg": "ECDH-ES", "enc": "A256GCM", "zip": "DEF"}
			""");

		assertRejectedWithInvalidCredentialRequest();
	}
}
