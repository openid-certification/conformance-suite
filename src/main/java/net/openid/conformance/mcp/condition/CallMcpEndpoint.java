package net.openid.conformance.mcp.condition;

import com.google.common.base.Strings;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.condition.client.AbstractCallProtectedResource;
import net.openid.conformance.mcp.JsonRpc;
import net.openid.conformance.mcp.McpConstants;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * Sends `mcp_outgoing_request` to the MCP server at `mcp_endpoint_url` over Streamable HTTP and
 * stores the raw HTTP response as `mcp_endpoint_response` (status, headers, body) plus, when a
 * JSON-RPC message could be extracted from a JSON or SSE body, `mcp_endpoint_response.body_json`.
 *
 * MCP-HTTP-sending-messages: "The client MUST use HTTP POST to send JSON-RPC messages"; "The
 * client MUST include an Accept header, listing both application/json and text/event-stream";
 * "The client MUST include request metadata headers". "The body of the POST request MUST be a
 * single JSON-RPC request or notification".
 * MCP-HTTP-protocol-version-header: every POST carries `MCP-Protocol-Version`.
 * MCP-HTTP-standard-request-headers: `Mcp-Method` on every request; `Mcp-Name` on tools/call,
 * resources/read and prompts/get, Base64-sentinel encoded when the value is not a valid header value.
 * MCP-AUTHZ-token-requirements: the token goes in `Authorization: Bearer`, never in the query.
 *
 * The bearer token is sent only when `access_token` is present and `mcp_send_access_token` is not
 * false - the first call is deliberately unauthenticated to obtain the WWW-Authenticate challenge.
 * All HTTP statuses are returned to the caller; separate conditions judge them.
 */
public class CallMcpEndpoint extends AbstractCallProtectedResource {

	public static final String RESPONSE_KEY = "mcp_endpoint_response";

	@Override
	@PreEnvironment(required = "mcp_outgoing_request", strings = {"mcp_endpoint_url", "mcp_protocol_version"})
	@PostEnvironment(required = RESPONSE_KEY)
	public Environment evaluate(Environment env) {
		return callProtectedResource(env);
	}

	@Override
	protected String getUri(Environment env) {
		return env.getString("mcp_endpoint_url");
	}

	@Override
	protected HttpMethod getMethod(Environment env) {
		return HttpMethod.POST;
	}

	@Override
	protected boolean treatAllHttpStatusAsSuccess() {
		return true;
	}

	@Override
	protected MediaType getContentType(Environment env) {
		return MediaType.APPLICATION_JSON;
	}

	@Override
	protected List<MediaType> getAcceptContentType(Environment env) {
		return List.of(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM);
	}

	@Override
	protected Object getBody(Environment env) {
		return env.getObject("mcp_outgoing_request").toString();
	}

	@Override
	protected HttpHeaders getHeaders(Environment env) {
		HttpHeaders headers = new HttpHeaders();
		JsonObject message = env.getObject("mcp_outgoing_request");
		String version = env.getString("mcp_protocol_version");

		Boolean sendToken = env.getBoolean("mcp_send_access_token");
		if (env.containsObject("access_token") && (sendToken == null || sendToken)) {
			headers.set(HttpHeaders.AUTHORIZATION, "Bearer " + getAccessToken(env));
		}

		boolean modern = McpConstants.DEFAULT_PROTOCOL_VERSION.compareTo(version) <= 0;
		// legacy: header required on all requests after initialize (and harmless on initialize)
		headers.set("MCP-Protocol-Version", version);

		if (modern) {
			String method = JsonRpc.getMethod(message);
			headers.set("Mcp-Method", method);
			JsonObject params = JsonRpc.getParams(message);
			if (params != null) {
				String nameField = switch (method) {
					case McpConstants.METHOD_TOOLS_CALL, "prompts/get" -> "name";
					case "resources/read" -> "uri";
					default -> null;
				};
				if (nameField != null && OIDFJSON.isString(params.get(nameField))) {
					headers.set("Mcp-Name", encodeHeaderValue(OIDFJSON.getString(params.get(nameField))));
				}
			}
		}
		String sessionId = env.getString("mcp_session_id");
		if (!modern && !Strings.isNullOrEmpty(sessionId)) {
			headers.set("Mcp-Session-Id", sessionId);
		}
		return headers;
	}

	/**
	 * MCP-HTTP-standard-request-headers: a value that is not a valid HTTP header value is sent as
	 * `=?base64?<base64>?=`.
	 */
	public static String encodeHeaderValue(String value) {
		boolean plain = !value.isEmpty();
		for (int i = 0; i < value.length() && plain; i++) {
			char c = value.charAt(i);
			plain = (c >= 0x21 && c <= 0x7E) || c == ' ' || c == '\t';
		}
		if (plain && !value.startsWith(McpConstants.BASE64_SENTINEL_PREFIX)) {
			return value;
		}
		return McpConstants.BASE64_SENTINEL_PREFIX
			+ Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8))
			+ McpConstants.BASE64_SENTINEL_SUFFIX;
	}

	@Override
	protected Environment handleClientResponse(Environment env, JsonObject responseCode, String responseBody, JsonObject responseHeaders, JsonObject fullResponse) {
		JsonObject stored = fullResponse.deepCopy();
		String contentType = responseHeaders.has("content-type") ? OIDFJSON.getString(responseHeaders.get("content-type")) : "";
		JsonElement bodyJson = null;
		if (!Strings.isNullOrEmpty(responseBody)) {
			if (contentType.toLowerCase().startsWith(McpConstants.MEDIA_TYPE_SSE)) {
				bodyJson = extractJsonRpcFromEventStream(responseBody, env.getObject("mcp_outgoing_request"));
				stored.addProperty("body_was_event_stream", true);
			} else {
				try {
					bodyJson = JsonParser.parseString(responseBody);
				} catch (JsonSyntaxException e) {
					stored.addProperty("body_json_parse_error", e.getMessage());
				}
			}
		}
		if (bodyJson != null) {
			stored.add("body_json", bodyJson);
		}
		env.putObject(RESPONSE_KEY, stored);
		logSuccess("Received response from the MCP endpoint", args("status", responseCode.get("code"), "headers", responseHeaders, "body", responseBody));
		return env;
	}

	/**
	 * MCP-HTTP-sending-messages: a server MAY answer with an SSE stream; the stream "SHOULD
	 * eventually include a JSON-RPC response for each JSON-RPC request sent". Returns the JSON-RPC
	 * response whose id matches the request, else the last parseable event, else null.
	 */
	static JsonElement extractJsonRpcFromEventStream(String body, JsonObject request) {
		List<JsonElement> events = new ArrayList<>();
		StringBuilder data = new StringBuilder();
		for (String rawLine : body.split("\r\n|\r|\n", -1)) {
			if (rawLine.isEmpty()) {
				if (data.length() > 0) {
					parseEvent(data.toString(), events);
					data.setLength(0);
				}
				continue;
			}
			if (rawLine.startsWith("data:")) {
				String d = rawLine.substring(5);
				if (d.startsWith(" ")) {
					d = d.substring(1);
				}
				if (data.length() > 0) {
					data.append('\n');
				}
				data.append(d);
			}
		}
		if (data.length() > 0) {
			parseEvent(data.toString(), events);
		}
		JsonElement id = request.get("id");
		JsonElement last = null;
		for (JsonElement ev : events) {
			last = ev;
			if (id != null && ev.isJsonObject() && id.equals(ev.getAsJsonObject().get("id"))) {
				return ev;
			}
		}
		return last;
	}

	private static void parseEvent(String data, List<JsonElement> events) {
		try {
			events.add(JsonParser.parseString(data));
		} catch (JsonSyntaxException e) {
			// not JSON; ignore (e.g. keep-alive comments are not data lines anyway)
		}
	}
}
