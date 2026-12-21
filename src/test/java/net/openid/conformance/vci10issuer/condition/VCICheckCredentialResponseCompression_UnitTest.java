package net.openid.conformance.vci10issuer.condition;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.openid.conformance.condition.Condition;
import net.openid.conformance.condition.ConditionError;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.testmodule.Environment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
class VCICheckCredentialResponseCompression_UnitTest {

	private VCICheckCredentialResponseCompression cond;

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private Environment env;

	@BeforeEach
	void setUp() {
		cond = new VCICheckCredentialResponseCompression();
		cond.setProperties("UNIT-TEST", eventLog, Condition.ConditionResult.INFO);
		env = new Environment();
	}

	private void putJweHeader(String headerJson) {
		JsonObject jwe = new JsonObject();
		jwe.add("jwe_header", JsonParser.parseString(headerJson));
		env.putObject("credential_response_jwe", jwe);
	}

	@Test
	void passesWhenResponseIsDeflateCompressed() {
		putJweHeader("""
			{"alg": "ECDH-ES", "enc": "A256GCM", "zip": "DEF"}
			""");
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	void failsWhenResponseIsNotCompressed() {
		putJweHeader("""
			{"alg": "ECDH-ES", "enc": "A256GCM"}
			""");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	void failsWhenResponseUsesAnotherCompressionAlgorithm() {
		putJweHeader("""
			{"alg": "ECDH-ES", "enc": "A256GCM", "zip": "GZIP"}
			""");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}

	@Test
	void failsWhenZipIsNotAString() {
		putJweHeader("""
			{"alg": "ECDH-ES", "enc": "A256GCM", "zip": ["DEF"]}
			""");
		assertThrows(ConditionError.class, () -> cond.execute(env));
	}
}
