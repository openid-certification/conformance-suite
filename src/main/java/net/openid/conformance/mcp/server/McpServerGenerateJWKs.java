package net.openid.conformance.mcp.server;

import net.openid.conformance.condition.as.OIDCCGenerateServerJWKs;

/**
 * Signing keys for the suite's MCP test authorization server: one ES256 and one RS256 key, each
 * with an explicit `alg`, matching the `id_token_signing_alg_values_supported` the metadata
 * advertises. No encryption keys are needed.
 */
public class McpServerGenerateJWKs extends OIDCCGenerateServerJWKs {

	@Override
	protected void setupParameters() {
		numberOfRSASigningKeysWithNoAlg = 0;
		numberOfECCurveP256SigningKeysWithNoAlg = 0;
		numberOfECCurveSECP256KSigningKeysWithNoAlg = 0;
		numberOfOKPSigningKeysWithNoAlg = 0;
		numberOfES256SigningKeys = 1;
		numberOfRSSigningKeys = 1;
		numberOfRSAEncKeys = 0;
		numberOfECEncKeys = 0;
	}
}
