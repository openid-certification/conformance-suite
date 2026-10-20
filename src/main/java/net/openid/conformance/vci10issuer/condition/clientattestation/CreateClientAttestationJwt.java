package net.openid.conformance.vci10issuer.condition.clientattestation;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jwt.JWTClaimsSet;
import net.openid.conformance.condition.PreEnvironment;
import net.openid.conformance.condition.as.clientattestation.ValidateClientAttestationTyp;
import net.openid.conformance.condition.client.AbstractSignJWT;
import net.openid.conformance.testmodule.Environment;
import net.openid.conformance.util.TestKeysAndCerts;

import java.time.Instant;

public class CreateClientAttestationJwt extends AbstractSignJWT {

	@Override
	@PreEnvironment(required = {"vci", "config", "client"})
	public Environment evaluate(Environment env) {

		// Read the new key first; fall back to the legacy vci.* key so existing stored
		// test configs keep working through a transition window.
		String issuer = env.getString("config", "client_attestation.issuer");
		if (issuer == null) {
			issuer = env.getString("config", "vci.client_attestation_issuer");
		}
		if (issuer == null || issuer.isBlank()) {
			throw error("Client attestation issuer must not be null or empty");
		}

		String clientId = env.getString("client", "client_id");
		if (clientId == null || clientId.isBlank()) {
			throw error("Client ID must not be null or empty");
		}

		// Read the new key first; fall back to the legacy vci.* key so existing stored
		// test configs keep working through a transition window.
		JsonElement clientAttesterKeysJwksEl = env.getElementFromObject("config", "client_attestation.attester_jwks");
		if (clientAttesterKeysJwksEl == null) {
			clientAttesterKeysJwksEl = env.getElementFromObject("config", "vci.client_attester_keys_jwks");
		}
		JsonObject jwks;
		if (clientAttesterKeysJwksEl == null) {
			// the built-in wallet provider certificate; its CA is published at /trust-anchors
			jwks = TestKeysAndCerts.getWalletAttestationSigner().jwksJson();
			log("No 'Client Attester Keys JWKS' in the 'Client Attestation' section of the test configuration; signing the"
					+ " client attestation with the suite's built-in wallet provider certificate",
				args("attester_certificate_subject", TestKeysAndCerts.getWalletAttestationSigner().getCert().getSubject().getName(),
					"wallet_provider_ca_url", TestKeysAndCerts.SuiteCa.WALLET_PROVIDER.getTrustAnchorUrl()));
		} else if (!clientAttesterKeysJwksEl.isJsonObject()) {
			throw error("'Client Attester Keys JWKS' field in the 'Client Attestation' section in the test configuration must be a JSON object containing a JWK Set",
				args("attester_jwks", clientAttesterKeysJwksEl));
		} else {
			jwks = clientAttesterKeysJwksEl.getAsJsonObject();
		}

		String clientInstanceKeyPublicString = env.getString("client", "client_instance_key_public");
		if (clientInstanceKeyPublicString == null) {
			throw error("client_instance_key_public could not be found");
		}

		JsonObject claims = new JsonObject();
		claims.addProperty("iss", issuer);
		claims.addProperty("sub", clientId);
		Instant iat = Instant.now();
		Instant exp = iat.plusSeconds(5 * 60);
		claims.addProperty("iat", iat.getEpochSecond());
		claims.addProperty("nbf", iat.getEpochSecond());
		claims.addProperty("exp", exp.getEpochSecond());

		JsonObject clientInstanceKeyPublic = JsonParser.parseString(clientInstanceKeyPublicString).getAsJsonObject();
		JsonObject cnf = new JsonObject();
		cnf.add("jwk", clientInstanceKeyPublic);
		claims.add("cnf", cnf);

		customizeClaims(claims);

		signJWT(env, claims, jwks, true, false,
			true, // see: https://openid.net/specs/openid4vc-high-assurance-interoperability-profile-1_0-03.html#section-4.3.1-2
			true);

		return env;
	}

	/**
	 * Hook for negative tests to tweak the claims before signing.
	 */
	protected void customizeClaims(JsonObject claims) {
	}

	@Override
	protected JOSEObjectType getMediaType() {
		return new JOSEObjectType(ValidateClientAttestationTyp.EXPECTED_TYP);
	}

	@Override
	protected void logSuccessByJWTType(Environment env, JWTClaimsSet claimSet, JWK jwk, JWSHeader header, String jws, JsonObject verifiableObj) {
		env.putString("client", "client_attestation", jws);
		logSuccess("Generated the Client Attestation JWT", args("client_attestation", verifiableObj));
	}
}
