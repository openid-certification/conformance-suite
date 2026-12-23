package net.openid.conformance.mcp;

/**
 * Names shared by the MCP building blocks: HTTP headers, JSON-RPC methods, the `_meta` keys of
 * the 2026-07-28 revision and the protocol-defined error codes.
 *
 * Section references are to https://modelcontextprotocol.io/specification/2026-07-28/ unless
 * stated otherwise.
 */
public final class McpConstants {

	private McpConstants() {
	}

	/** The protocol revision the suite pins by default (INSTRUCTIONS Q4 placeholder). */
	public static final String DEFAULT_PROTOCOL_VERSION = "2026-07-28";

	/** Last revision that still uses the `initialize` handshake. */
	public static final String LEGACY_PROTOCOL_VERSION = "2025-11-25";

	/** The version a server assumes when a legacy request omits the version header (2025-11-25 transports#protocol-version-header). */
	public static final String LEGACY_ASSUMED_PROTOCOL_VERSION = "2025-03-26";

	// basic/transports/streamable-http#request-metadata
	public static final String HEADER_PROTOCOL_VERSION = "mcp-protocol-version";
	public static final String HEADER_METHOD = "mcp-method";
	public static final String HEADER_NAME = "mcp-name";
	public static final String HEADER_SESSION_ID = "mcp-session-id";
	public static final String HEADER_LAST_EVENT_ID = "last-event-id";

	public static final String BASE64_SENTINEL_PREFIX = "=?base64?";
	public static final String BASE64_SENTINEL_SUFFIX = "?=";

	// basic/index#_meta
	public static final String META_PROTOCOL_VERSION = "io.modelcontextprotocol/protocolVersion";
	public static final String META_CLIENT_CAPABILITIES = "io.modelcontextprotocol/clientCapabilities";
	public static final String META_CLIENT_INFO = "io.modelcontextprotocol/clientInfo";
	public static final String META_SERVER_INFO = "io.modelcontextprotocol/serverInfo";

	public static final String METHOD_SERVER_DISCOVER = "server/discover";
	public static final String METHOD_TOOLS_LIST = "tools/list";
	public static final String METHOD_TOOLS_CALL = "tools/call";
	public static final String METHOD_INITIALIZE = "initialize";
	public static final String METHOD_INITIALIZED = "notifications/initialized";
	public static final String METHOD_PING = "ping";

	public static final String RESULT_TYPE_COMPLETE = "complete";

	// basic/index#error-codes
	public static final int ERROR_INVALID_PARAMS = -32602;
	public static final int ERROR_METHOD_NOT_FOUND = -32601;
	public static final int ERROR_INVALID_REQUEST = -32600;
	public static final int ERROR_PARSE = -32700;
	public static final int ERROR_HEADER_MISMATCH = -32020;
	public static final int ERROR_MISSING_CLIENT_CAPABILITY = -32021;
	public static final int ERROR_UNSUPPORTED_PROTOCOL_VERSION = -32022;

	/** The one trivial tool the suite's MCP server offers (INSTRUCTIONS BB1). */
	public static final String TEST_TOOL_NAME = "echo";

	public static final String MEDIA_TYPE_SSE = "text/event-stream";
}
