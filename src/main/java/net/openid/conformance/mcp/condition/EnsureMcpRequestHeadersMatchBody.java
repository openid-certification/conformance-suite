package net.openid.conformance.mcp.condition;

import com.google.common.base.Strings;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.mcp.JsonRpc;
import net.openid.conformance.mcp.McpConstants;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.testmodule.OIDFJSON;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Validates the mirrored request headers of the 2026-07-28 Streamable HTTP transport against the
 * JSON-RPC body.
 *
 * MCP-HTTP-protocol-version-header: "Every POST request to the MCP endpoint MUST include an
 * MCP-Protocol-Version header. The header value MUST match the io.modelcontextprotocol/protocolVersion
 * field carried in the request body's _meta. If the values do not match, the server MUST reject the
 * request with 400 Bad Request and a HeaderMismatch JSON-RPC error."
 * MCP-HTTP-standard-request-headers: Mcp-Method (all requests) and Mcp-Name (tools/call,
 * resources/read, prompts/get) "are REQUIRED for compliance".
 * MCP-HTTP-server-validation: a missing required header, a mismatching value or invalid characters
 * → 400 and JSON-RPC error -32020; Mcp-Name is decoded from the Base64 sentinel form before comparison.
 * MCP-HTTP-case-sensitivity: header names are compared case-insensitively, values case-sensitively.
 *
 * Only applied to JSON-RPC requests: the revision states header requirements for notification
 * POSTs are not defined.
 */
public class EnsureMcpRequestHeadersMatchBody extends AbstractMcpRequestCheck {

	@Override
	@PreEnvironment(required = {"incoming_request", "mcp_request"})
	public Environment evaluate(Environment env) {
		JsonObject message = env.getObject("mcp_request");
		if (!JsonRpc.isRequest(message)) {
			logSuccess("Body is a notification; this revision defines no header requirements for notification POSTs");
			return env;
		}
		// TestDispatcher lower-cases header names, which gives the case-insensitive comparison for free
		String headerVersion = env.getString("incoming_request", "headers." + McpConstants.HEADER_PROTOCOL_VERSION);
		String headerMethod = env.getString("incoming_request", "headers." + McpConstants.HEADER_METHOD);
		String headerName = env.getString("incoming_request", "headers." + McpConstants.HEADER_NAME);

		String method = JsonRpc.getMethod(message);
		JsonObject params = JsonRpc.getParams(message);
		JsonObject meta = params != null && params.has("_meta") && params.get("_meta").isJsonObject() ? params.getAsJsonObject("_meta") : null;
		String bodyVersion = meta != null ? stringOrNull(meta.get(McpConstants.META_PROTOCOL_VERSION)) : null;

		if (Strings.isNullOrEmpty(headerVersion)) {
			throw reject(env, 400, McpConstants.ERROR_HEADER_MISMATCH, "MCP-Protocol-Version header is missing");
		}
		if (bodyVersion != null && !headerVersion.equals(bodyVersion)) {
			throw reject(env, 400, McpConstants.ERROR_HEADER_MISMATCH,
				"MCP-Protocol-Version header does not match _meta protocolVersion in the body",
				args("header", headerVersion, "body", bodyVersion));
		}
		if (Strings.isNullOrEmpty(headerMethod)) {
			throw reject(env, 400, McpConstants.ERROR_HEADER_MISMATCH, "Mcp-Method header is missing", args("method", method));
		}
		if (!headerMethod.equals(method)) {
			throw reject(env, 400, McpConstants.ERROR_HEADER_MISMATCH,
				"Header mismatch: Mcp-Method header value does not match body method",
				args("header", headerMethod, "body", method));
		}

		boolean nameRequired = McpConstants.METHOD_TOOLS_CALL.equals(method) || "resources/read".equals(method) || "prompts/get".equals(method);
		if (nameRequired) {
			String bodyName = null;
			if (params != null) {
				bodyName = stringOrNull(params.get(McpConstants.METHOD_TOOLS_CALL.equals(method) || "prompts/get".equals(method) ? "name" : "uri"));
			}
			if (Strings.isNullOrEmpty(headerName)) {
				throw reject(env, 400, McpConstants.ERROR_HEADER_MISMATCH, "Mcp-Name header is missing", args("method", method, "body_name", bodyName));
			}
			String decoded = decodeSentinel(env, headerName);
			if (bodyName == null || !decoded.equals(bodyName)) {
				throw reject(env, 400, McpConstants.ERROR_HEADER_MISMATCH,
					"Header mismatch: Mcp-Name header value does not match body value",
					args("header", headerName, "decoded_header", decoded, "body", bodyName));
			}
		} else if (headerName != null) {
			// MCP-HTTP-standard-request-headers only requires Mcp-Name for the three methods; an
			// extra one is permitted but still has to be well-formed
			decodeSentinel(env, headerName);
		}

		logSuccess("Mirrored request headers match the JSON-RPC body",
			args("mcp_protocol_version", headerVersion, "mcp_method", headerMethod, "mcp_name", headerName));
		return env;
	}

	private String decodeSentinel(Environment env, String value) {
		if (value.startsWith(McpConstants.BASE64_SENTINEL_PREFIX) && value.endsWith(McpConstants.BASE64_SENTINEL_SUFFIX)) {
			String b64 = value.substring(McpConstants.BASE64_SENTINEL_PREFIX.length(), value.length() - McpConstants.BASE64_SENTINEL_SUFFIX.length());
			try {
				return new String(Base64.getDecoder().decode(b64), StandardCharsets.UTF_8);
			} catch (IllegalArgumentException e) {
				throw reject(env, 400, McpConstants.ERROR_HEADER_MISMATCH, "Mcp-Name header uses the Base64 sentinel form but is not valid Base64", args("header", value));
			}
		}
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			// visible ASCII plus space/tab, per RFC 9110 field-value rules
			if (c < 0x20 && c != '\t' || c >= 0x7f) {
				throw reject(env, 400, McpConstants.ERROR_HEADER_MISMATCH, "Mcp-Name header contains characters that are not valid in a plain header value and is not Base64 sentinel encoded", args("header", value));
			}
		}
		return value;
	}

	private static String stringOrNull(JsonElement el) {
		return el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isString() ? OIDFJSON.getString(el) : null;
	}
}
