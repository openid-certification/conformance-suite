package net.openid.conformance.ui;

import net.openid.conformance.security.idp.IdentityProviders;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

public class UIController_UnitTest {

	/**
	 * The identity providers are public, so they must carry what the login page needs and
	 * nothing else - in particular no client credentials.
	 */
	@Test
	public void identityProviders_listOnlyIdAndName() {
		IdentityProviders providers = new IdentityProviders(new MockEnvironment()
			.withProperty("oidc.gitlab.clientid", "gitlab-client")
			.withProperty("oidc.gitlab.secret", "gitlab-secret"));

		assertThat(new UIController(providers).getIdentityProviders())
			.isEqualTo(List.of(new UIController.IdentityProviderEntry("gitlab", "GitLab")));
	}

	@Test
	public void identityProviders_isEmptyWhenNoneIsConfigured() {
		assertThat(new UIController(new IdentityProviders(new MockEnvironment())).getIdentityProviders()).isEmpty();
	}
}
