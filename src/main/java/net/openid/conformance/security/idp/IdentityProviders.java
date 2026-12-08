package net.openid.conformance.security.idp;

import org.springframework.core.env.Environment;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

/**
 * The OpenID Identity Providers users can sign in with.
 * <p>
 * Each provider is configured under {@code oidc.<id>.*} and is offered only when
 * both {@code oidc.<id>.clientid} and {@code oidc.<id>.secret} are set, so an
 * installation that has not registered a client with a provider shows no button
 * for it rather than one that fails at the provider.
 * <p>
 * {@code oidc.<id>.id-token-signed-response-alg} names the one JWS algorithm the
 * provider signs the suite's ID tokens with (the client's registered
 * {@code id_token_signed_response_alg}); RS256 when unset. It is configuration
 * because a provider's discovery document lists every algorithm it can sign with,
 * not the one it uses for this client.
 */
@Component
public class IdentityProviders {

	/**
	 * The providers the suite knows how to offer, in the order the login page
	 * offers them. Each carries the defaults that apply when its
	 * {@code oidc.<id>.*} properties do not override them; the client id and
	 * secret are null because they exist only in configuration. They are templates
	 * that stay as they are: a configured provider is a new object.
	 */
	static final List<IdentityProvider> BUILTIN = List.of(
		new IdentityProvider("google", "Google", "https://accounts.google.com", "email"),
		new IdentityProvider("gitlab", "GitLab", "https://gitlab.com", "preferred_username"));

	private final List<IdentityProvider> configured;

	public IdentityProviders(Environment environment) {
		this.configured = BUILTIN.stream()
			.map(builtin -> configured(environment, builtin))
			.filter(Objects::nonNull)
			.toList();
	}

	/** The providers that are configured, in the order the login page offers them. */
	public List<IdentityProvider> configured() {
		return configured;
	}

	/**
	 * @param identityProvider the built-in provider whose {@code oidc.<id>.*} properties are read
	 * @return the provider as configured, or null when it has no client id or secret
	 */
	private static IdentityProvider configured(Environment environment, IdentityProvider identityProvider) {
		String prefix = "oidc." + identityProvider.getId() + ".";
		String clientId = environment.getProperty(prefix + "clientid");
		String clientSecret = environment.getProperty(prefix + "secret");
		if (clientId == null || clientId.isBlank() || clientSecret == null || clientSecret.isBlank()) {
			return null;
		}
		String issuer = environment.getProperty(prefix + "iss");
		if (issuer == null || issuer.isBlank()) {
			issuer = identityProvider.getIssuer();
		}
		return new IdentityProvider(identityProvider.getId(), identityProvider.getDisplayName(), issuer.trim(), clientId.trim(),
			clientSecret.trim(), identityProvider.getUserNameAttribute(),
			idTokenSigningAlgorithm(environment, prefix + "id-token-signed-response-alg",
				identityProvider.getIdTokenSigningAlgorithm()));
	}

	private static SignatureAlgorithm idTokenSigningAlgorithm(Environment environment, String property,
		SignatureAlgorithm fallback) {
		String name = environment.getProperty(property);
		if (name == null || name.isBlank()) {
			return fallback;
		}
		// SignatureAlgorithm covers only the RS*, ES* and PS* signature algorithms, so
		// "none" and the HS* MAC algorithms are rejected here.
		SignatureAlgorithm algorithm = SignatureAlgorithm.from(name.trim());
		if (algorithm == null) {
			throw new IllegalStateException(property + " must name one JWS signature algorithm, such as RS256 or"
				+ " ES256, but is '" + name + "'");
		}
		return algorithm;
	}
}
