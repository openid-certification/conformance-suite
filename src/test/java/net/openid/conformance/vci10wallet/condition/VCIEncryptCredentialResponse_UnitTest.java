package net.openid.conformance.vci10wallet.condition;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.nimbusds.jose.JWEAlgorithm;
import com.nimbusds.jose.JWEObject;
import com.nimbusds.jose.crypto.ECDHDecrypter;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import net.openid.conformance.condition.Condition;
import net.openid.conformance.condition.ConditionError;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;
import net.openid.conformance.vci10wallet.VCICredentialIssuerMetadataBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
class VCIEncryptCredentialResponse_UnitTest {

	private VCIEncryptCredentialResponse cond;

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private Environment env;

	private ECKey walletKey;

	private JsonObject credentialResponse;

	@BeforeEach
	void setUp() throws Exception {
		cond = new VCIEncryptCredentialResponse();
		cond.setProperties("UNIT-TEST", eventLog, Condition.ConditionResult.FAILURE);
		env = new Environment();

		walletKey = new ECKeyGenerator(Curve.P_256)
			.algorithm(JWEAlgorithm.ECDH_ES)
			.keyUse(KeyUse.ENCRYPTION)
			.generate();

		credentialResponse = JsonParser.parseString("""
			{"credentials": [{"credential": "eyJ.example.credential"}]}
			""").getAsJsonObject();
		env.putObject("credential_endpoint_response", credentialResponse);

		JsonObject metadata = new JsonObject();
		metadata.add("credential_response_encryption", VCICredentialIssuerMetadataBuilder.createResponseEncryptionConfig());
		env.putObject("credential_issuer_metadata", metadata);
	}

	private void putRequest(JsonElement zip) {
		JsonObject responseEncryption = new JsonObject();
		responseEncryption.add("jwk", JsonParser.parseString(walletKey.toPublicJWK().toJSONString()));
		responseEncryption.addProperty("enc", "A256GCM");
		if (zip != null) {
			responseEncryption.add("zip", zip);
		}

		JsonObject bodyJson = new JsonObject();
		bodyJson.addProperty("credential_configuration_id", "UniversityDegreeCredential");
		bodyJson.add("credential_response_encryption", responseEncryption);

		JsonObject incomingRequest = new JsonObject();
		incomingRequest.add("body_json", bodyJson);
		env.putObject("incoming_request", incomingRequest);
	}

	private JWEObject decryptResponse() throws Exception {
		String encrypted = env.getString("encrypted_credential_response");
		assertNotNull(encrypted);
		JWEObject jwe = JWEObject.parse(encrypted);
		jwe.decrypt(new ECDHDecrypter(walletKey));
		return jwe;
	}

	private void assertRejectedWithInvalidEncryptionParameters() {
		assertThrows(ConditionError.class, () -> cond.execute(env));
		assertNull(env.getString("encrypted_credential_response"));
		assertEquals("invalid_encryption_parameters",
			OIDFJSON.getString(env.getElementFromObject("vci", "credential_error_response.body.error")));
	}

	@Test
	void encryptsWithoutCompressionWhenZipIsNotRequested() throws Exception {
		putRequest(null);

		assertDoesNotThrow(() -> cond.execute(env));

		JWEObject jwe = decryptResponse();
		assertNull(jwe.getHeader().getCompressionAlgorithm());
		assertEquals(credentialResponse, JsonParser.parseString(jwe.getPayload().toString()));
	}

	@Test
	void compressesWhenAdvertisedZipIsRequested() throws Exception {
		putRequest(new JsonPrimitive("DEF"));

		assertDoesNotThrow(() -> cond.execute(env));

		JWEObject jwe = decryptResponse();
		assertEquals("DEF", jwe.getHeader().getCompressionAlgorithm().getName());
		assertEquals(credentialResponse, JsonParser.parseString(jwe.getPayload().toString()));
	}

	@Test
	void rejectsZipValueThatIsNotAdvertised() {
		putRequest(new JsonPrimitive("GZIP"));

		assertRejectedWithInvalidEncryptionParameters();
	}

	@Test
	void rejectsZipWhenMetadataDoesNotAdvertiseCompression() {
		env.getObject("credential_issuer_metadata")
			.getAsJsonObject("credential_response_encryption")
			.remove("zip_values_supported");
		putRequest(new JsonPrimitive("DEF"));

		assertRejectedWithInvalidEncryptionParameters();
	}

	@Test
	void rejectsZipThatIsNotAString() {
		JsonArray zip = new JsonArray();
		zip.add("DEF");
		putRequest(zip);

		assertRejectedWithInvalidEncryptionParameters();
	}
}
