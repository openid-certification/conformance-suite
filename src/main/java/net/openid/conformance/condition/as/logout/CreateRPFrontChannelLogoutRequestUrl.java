package net.openid.conformance.condition.as.logout;

import net.openid.conformance.condition.AbstractCondition;
import net.openid.conformance.condition.PostEnvironment;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.util.OAuthUriUtil;

import java.util.LinkedHashMap;
import java.util.Map;

public class CreateRPFrontChannelLogoutRequestUrl extends AbstractCondition {

	@Override
	@PreEnvironment(required = { "client", "session_state_data"})
	@PostEnvironment(strings = {"rp_frontchannel_logout_uri_request_url"})
	public Environment evaluate(Environment env) {
		String frontchannelLogoutUri = env.getString("client", "frontchannel_logout_uri");
		Boolean sessionRequired = env.getBoolean("client", "frontchannel_logout_session_required");

		if(frontchannelLogoutUri==null || frontchannelLogoutUri.isEmpty()) {
			throw error("frontchannel_logout_uri is not defined for the client");
		}

		Map<String, String> params = new LinkedHashMap<>();
		if(sessionRequired!=null && sessionRequired.booleanValue()) {
			params.put("iss", env.getString("issuer"));
			params.put("sid", env.getString("session_state_data", "sid"));
		}
		String url = OAuthUriUtil.appendFormUrlEncodedQuery(frontchannelLogoutUri, params);
		log("Created frontchannel_logout_uri request url", args("url", url));
		env.putString("rp_frontchannel_logout_uri_request_url", url);
		return env;
	}

}
