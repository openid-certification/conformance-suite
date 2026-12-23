package net.openid.conformance.mcp.condition;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Fabricated fixtures for the MCP unit tests. Nothing here is real participant data.
 */
public final class McpTestData {

	public static final String BASE_URL = "https://suite.test.example:8443/test/a/mcp-test";
	public static final String MCP_ENDPOINT = BASE_URL + "/mcp";
	public static final String ISSUER = BASE_URL + "/as";
	public static final String TEST_TOKEN = "test-access-token-not-real-0001";

	private McpTestData() {
	}

	public static JsonObject json(String s) {
		return JsonParser.parseString(s).getAsJsonObject();
	}

	/** An incoming_request as TestDispatcher would build it, with lowercase header names. */
	public static JsonObject incomingRequest(String method, String headersJson, String body) {
		JsonObject req = new JsonObject();
		req.addProperty("method", method);
		req.addProperty("request_url", MCP_ENDPOINT);
		req.add("headers", json(headersJson));
		req.add("query_string_params", new JsonObject());
		if (body != null) {
			req.addProperty("body", body);
			try {
				req.add("body_json", JsonParser.parseString(body));
			} catch (RuntimeException e) {
				req.addProperty("body_json_parse_error", e.getMessage());
			}
		}
		return req;
	}

	public static String modernHeaders(String method, String name) {
		StringBuilder sb = new StringBuilder("{\"accept\": \"application/json, text/event-stream\", \"content-type\": \"application/json\",");
		sb.append("\"mcp-protocol-version\": \"2026-07-28\", \"mcp-method\": \"").append(method).append('"');
		if (name != null) {
			sb.append(", \"mcp-name\": \"").append(name).append('"');
		}
		sb.append(", \"authorization\": \"Bearer ").append(TEST_TOKEN).append("\"}");
		return sb.toString();
	}

	public static String modernBody(String method, String id, String extraParams) {
		return "{\"jsonrpc\": \"2.0\", \"id\": " + id + ", \"method\": \"" + method + "\", \"params\": {"
			+ (extraParams == null ? "" : extraParams + ", ")
			+ "\"_meta\": {\"io.modelcontextprotocol/protocolVersion\": \"2026-07-28\", \"io.modelcontextprotocol/clientCapabilities\": {}, "
			+ "\"io.modelcontextprotocol/clientInfo\": {\"name\": \"unit test client\", \"version\": \"0\"}}}}";
	}
}
