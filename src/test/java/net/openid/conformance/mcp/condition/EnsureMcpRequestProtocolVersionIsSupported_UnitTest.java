package net.openid.conformance.mcp.condition;

import com.google.gson.JsonObject;
import net.openid.conformance.condition.Condition.ConditionResult;
import net.openid.conformance.condition.ConditionError;
import net.openid.conformance.logging.BsonEncoding;
import net.openid.conformance.logging.TestInstanceEventLog;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
public class EnsureMcpRequestProtocolVersionIsSupported_UnitTest {

	@Spy
	private Environment env = new Environment();

	private final TestInstanceEventLog eventLog = BsonEncoding.testInstanceEventLog();

	private EnsureMcpRequestProtocolVersionIsSupported cond;

	@BeforeEach
	public void setUp() {
		cond = new EnsureMcpRequestProtocolVersionIsSupported();
		cond.setProperties("UNIT-TEST", eventLog, ConditionResult.INFO);
		env.putString("mcp_supported_protocol_versions", "2026-07-28 2025-11-25");
	}

	@Test
	public void supportedVersionPasses() {
		env.putString("mcp_request_protocol_version", "2025-11-25");
		assertDoesNotThrow(() -> cond.execute(env));
	}

	@Test
	public void unsupportedVersionFailsWithErrorData() {
		env.putString("mcp_request_protocol_version", "2024-11-05");
		assertThrows(ConditionError.class, () -> cond.execute(env));
		JsonObject err = env.getObject(AbstractMcpRequestCheck.ERROR_KEY);
		assertThat(OIDFJSON.getInt(err.get("http_status"))).isEqualTo(400);
		assertThat(OIDFJSON.getInt(err.get("code"))).isEqualTo(-32022);
		assertThat(err.getAsJsonObject("data").getAsJsonArray("supported")).hasSize(2);
		assertThat(OIDFJSON.getString(err.getAsJsonObject("data").get("requested"))).isEqualTo("2024-11-05");
	}
}
