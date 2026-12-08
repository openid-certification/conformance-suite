package net.openid.conformance.security.idp;

import net.openid.conformance.security.LazyClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrations;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;

import java.util.Objects;

/**
 * An OpenID Provider users can sign in with. One held by
 * {@link IdentityProviders#configured()} is configured and so offered for login;
 * the built-in ones in {@link IdentityProviders#BUILTIN} only carry defaults and
 * have no client id or secret.
 */
public class IdentityProvider {

	private String id;
	private String displayName;
	private String issuer;
	private String clientId;
	private String clientSecret;
	private String userNameAttribute;
	private SignatureAlgorithm idTokenSigningAlgorithm;

	public IdentityProvider() {
	}

	/**
	 * @param id                      the registration id
	 * @param displayName             shown on the login button
	 * @param issuer                  the issuer whose discovery document describes it
	 * @param clientId                the suite's client id at the provider
	 * @param clientSecret            the suite's client secret at the provider
	 * @param userNameAttribute       the claim Spring uses as the principal's name
	 * @param idTokenSigningAlgorithm the algorithm the provider signs ID tokens with
	 */
	public IdentityProvider(String id, String displayName, String issuer, String clientId, String clientSecret,
							String userNameAttribute, SignatureAlgorithm idTokenSigningAlgorithm) {
		this.id = id;
		this.displayName = displayName;
		this.issuer = issuer;
		this.clientId = clientId;
		this.clientSecret = clientSecret;
		this.userNameAttribute = userNameAttribute;
		this.idTokenSigningAlgorithm = idTokenSigningAlgorithm;
	}

	/**
	 * A built-in provider: its defaults, without the client id and secret that
	 * exist only in configuration. ID tokens are taken to be signed with RS256
	 * unless configured otherwise.
	 *
	 * @param id                the registration id
	 * @param displayName       shown on the login button
	 * @param issuer            the issuer used unless another is configured
	 * @param userNameAttribute the claim Spring uses as the principal's name
	 */
	public IdentityProvider(String id, String displayName, String issuer, String userNameAttribute) {
		this(id, displayName, issuer, null, null, userNameAttribute, SignatureAlgorithm.RS256);
	}

	/**
	 * Builds the client registration, fetching the issuer's discovery document.
	 * This is network I/O; see {@link LazyClientRegistrationRepository} for when it
	 * happens.
	 */
	public ClientRegistration toClientRegistration() {
		return ClientRegistrations.fromIssuerLocation(issuer)
			.registrationId(id)
			.clientName(displayName)
			.clientId(clientId)
			.clientSecret(clientSecret)
			.clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
			.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
			.redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
			.scope("openid", "email")
			.userNameAttributeName(userNameAttribute)
			.build();
	}

	/** The registration id. */
	public String getId() {
		return id;
	}

	public void setId(String id) {
		this.id = id;
	}

	/** Shown on the login button. */
	public String getDisplayName() {
		return displayName;
	}

	public void setDisplayName(String displayName) {
		this.displayName = displayName;
	}

	/** The issuer whose discovery document describes the provider. */
	public String getIssuer() {
		return issuer;
	}

	public void setIssuer(String issuer) {
		this.issuer = issuer;
	}

	/** The suite's client id at the provider. */
	public String getClientId() {
		return clientId;
	}

	public void setClientId(String clientId) {
		this.clientId = clientId;
	}

	/** The suite's client secret at the provider. */
	public String getClientSecret() {
		return clientSecret;
	}

	public void setClientSecret(String clientSecret) {
		this.clientSecret = clientSecret;
	}

	/** The claim Spring uses as the principal's name. */
	public String getUserNameAttribute() {
		return userNameAttribute;
	}

	public void setUserNameAttribute(String userNameAttribute) {
		this.userNameAttribute = userNameAttribute;
	}

	/** The algorithm the provider signs ID tokens with. */
	public SignatureAlgorithm getIdTokenSigningAlgorithm() {
		return idTokenSigningAlgorithm;
	}

	public void setIdTokenSigningAlgorithm(SignatureAlgorithm idTokenSigningAlgorithm) {
		this.idTokenSigningAlgorithm = idTokenSigningAlgorithm;
	}

	@Override
	public boolean equals(Object obj) {
		if (obj == this) {
			return true;
		}
		if (!(obj instanceof IdentityProvider that)) {
			return false;
		}
		return Objects.equals(this.id, that.id) &&
			Objects.equals(this.displayName, that.displayName) &&
			Objects.equals(this.issuer, that.issuer) &&
			Objects.equals(this.clientId, that.clientId) &&
			Objects.equals(this.clientSecret, that.clientSecret) &&
			Objects.equals(this.userNameAttribute, that.userNameAttribute) &&
			Objects.equals(this.idTokenSigningAlgorithm, that.idTokenSigningAlgorithm);
	}

	@Override
	public int hashCode() {
		return Objects.hash(id, displayName, issuer, clientId, clientSecret, userNameAttribute, idTokenSigningAlgorithm);
	}

	@Override
	public String toString() {
		return "IdentityProvider[" +
			"id=" + id + ", " +
			"displayName=" + displayName + ", " +
			"issuer=" + issuer + ", " +
			"clientId=" + clientId + ", " +
			"clientSecret=<redacted>, " +
			"userNameAttribute=" + userNameAttribute + ", " +
			"idTokenSigningAlgorithm=" + idTokenSigningAlgorithm + ']';
	}

}
