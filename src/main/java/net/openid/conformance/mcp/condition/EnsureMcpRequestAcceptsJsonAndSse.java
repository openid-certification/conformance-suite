package net.openid.conformance.mcp.condition;

import com.google.common.base.Strings;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;

import java.util.Arrays;
import java.util.Locale;

/**
 * MCP-HTTP-sending-messages item 2: "The client MUST include an Accept header listing both
 * application/json and text/event-stream as supported content types."
 */
public class EnsureMcpRequestAcceptsJsonAndSse extends AbstractMcpRequestCheck {

	@Override
	@PreEnvironment(required = "incoming_request")
	public Environment evaluate(Environment env) {
		String accept = env.getString("incoming_request", "headers.accept");
		if (Strings.isNullOrEmpty(accept)) {
			throw reject(env, 406, null, "Accept header is missing from the request");
		}
		boolean json = false;
		boolean sse = false;
		for (String part : accept.split(",")) {
			String mediaType = part.split(";")[0].trim().toLowerCase(Locale.ROOT);
			json |= mediaType.equals("application/json");
			sse |= mediaType.equals("text/event-stream");
		}
		if (json && sse) {
			logSuccess("Accept header lists both application/json and text/event-stream", args("accept", accept));
			return env;
		}
		throw reject(env, 406, null, "Accept header must list both application/json and text/event-stream",
			args("accept", accept, "has_application_json", json, "has_text_event_stream", sse,
				"expected", Arrays.asList("application/json", "text/event-stream")));
	}
}
