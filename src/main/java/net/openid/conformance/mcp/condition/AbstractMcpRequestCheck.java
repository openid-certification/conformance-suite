package net.openid.conformance.mcp.condition;

import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.ConditionError;
import net.openid.conformance.testmodule.Environment;

import java.util.Map;

/**
 * Base class for checks the suite's MCP server applies to an inbound request. A failing check is
 * reported through the normal condition mechanism (so its severity is whatever the module
 * configured) and, additionally, the HTTP status and JSON-RPC error the server must answer with
 * are recorded in {@link #ERROR_KEY} so the module can send the response the specification
 * requires without stopping the test.
 */
public abstract class AbstractMcpRequestCheck extends AbstractCondition {

	public static final String ERROR_KEY = "mcp_request_error";

	/**
	 * Records the response the server must give and returns the ConditionError to throw.
	 *
	 * @param httpStatus   HTTP status for the response
	 * @param jsonRpcCode  JSON-RPC error code, or null when the body carries no JSON-RPC error
	 */
	protected ConditionError reject(Environment env, int httpStatus, Integer jsonRpcCode, String message, Map<String, Object> args) {
		JsonObject error = new JsonObject();
		error.addProperty("http_status", httpStatus);
		if (jsonRpcCode != null) {
			error.addProperty("code", jsonRpcCode);
		}
		error.addProperty("message", message);
		env.putObject(ERROR_KEY, error);
		return args == null ? error(message) : error(message, args);
	}

	protected ConditionError reject(Environment env, int httpStatus, Integer jsonRpcCode, String message) {
		return reject(env, httpStatus, jsonRpcCode, message, null);
	}
}
