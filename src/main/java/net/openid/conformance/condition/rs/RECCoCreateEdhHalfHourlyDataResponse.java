package net.openid.conformance.condition.rs;

import com.google.common.base.Strings;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Playing the EDH, build the response for the half-hourly metering data endpoint.
 *
 * SPIKE: the EDH data API is not yet published, so the body is an illustrative placeholder only.
 * Replace with a body matching the RECCo EDH API specification once available.
 */
public class RECCoCreateEdhHalfHourlyDataResponse extends AbstractCondition {

	@Override
	@PreEnvironment(strings = "fapi_interaction_id")
	@PostEnvironment(required = {"edh_data_endpoint_response", "edh_data_endpoint_response_headers"})
	public Environment evaluate(Environment env) {
		String fapiInteractionId = env.getString("fapi_interaction_id");
		if (Strings.isNullOrEmpty(fapiInteractionId)) {
			throw error("Couldn't find FAPI Interaction ID");
		}

		Instant start = Instant.now().truncatedTo(ChronoUnit.DAYS).minus(1, ChronoUnit.DAYS);

		JsonArray readings = new JsonArray();
		for (int i = 0; i < 2; i++) {
			JsonObject reading = new JsonObject();
			reading.addProperty("start", start.plus(30L * i, ChronoUnit.MINUTES).toString());
			reading.addProperty("end", start.plus(30L * (i + 1), ChronoUnit.MINUTES).toString());
			reading.addProperty("consumption_kwh", 0.25 + i * 0.1);
			readings.add(reading);
		}

		JsonObject response = new JsonObject();
		response.addProperty("mpan", RECCoRsPathConstants.RECCO_TEST_MPAN);
		response.add("readings", readings);

		JsonObject headers = new JsonObject();
		headers.addProperty("x-fapi-interaction-id", fapiInteractionId);
		headers.addProperty("content-type", "application/json");

		env.putObject("edh_data_endpoint_response", response);
		env.putObject("edh_data_endpoint_response_headers", headers);

		logSuccess("Created EDH half-hourly data response (placeholder data, pending the RECCo EDH API specification)",
			args("edh_data_endpoint_response", response, "edh_data_endpoint_response_headers", headers));
		return env;
	}
}
