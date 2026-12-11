package net.openid.conformance.ui;

import net.openid.conformance.info.TestPlanService;
import net.openid.conformance.security.AuthenticationFacade;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;

import java.net.URI;
import java.util.Arrays;

/**
 * Pins the auth-aware home routing contract ({@link HomeController}): anonymous
 * visitors land on the login page, users with plans on the plans home, users
 * without any on the page that schedules a first one, and the redirect stays
 * temporary so browsers never cache the decision.
 *
 * Pure unit test by repo convention — there is no MockMvc/@SpringBootTest
 * infrastructure (see the header of frontend/e2e/plans-url-compat.spec.js), so
 * the branch logic is pinned here and the full-stack behaviour is covered by
 * live smoke against a non-dev profile.
 */
@ExtendWith(MockitoExtension.class)
public class HomeController_UnitTest {

	@Mock
	private AuthenticationFacade authenticationFacade;

	@Mock
	private TestPlanService testPlanService;

	@InjectMocks
	private HomeController controller;

	@Test
	public void user_with_plans_is_redirected_to_the_plans_home() {
		Mockito.when(authenticationFacade.isUser()).thenReturn(true);
		Mockito.when(testPlanService.currentUserHasPlansToList()).thenReturn(true);

		ResponseEntity<Void> response = controller.home();

		Assertions.assertEquals(HttpStatus.FOUND, response.getStatusCode());
		Assertions.assertEquals(URI.create("/plans.html"), response.getHeaders().getLocation());
	}

	@Test
	public void user_without_plans_is_redirected_to_schedule_a_first_one() {
		Mockito.when(authenticationFacade.isUser()).thenReturn(true);
		Mockito.when(testPlanService.currentUserHasPlansToList()).thenReturn(false);

		ResponseEntity<Void> response = controller.home();

		// Temporary like the others: the answer changes with the user's first plan.
		Assertions.assertEquals(HttpStatus.FOUND, response.getStatusCode());
		Assertions.assertEquals(URI.create("/schedule-test.html"), response.getHeaders().getLocation());
	}

	@Test
	public void admin_authority_alone_is_enough_to_be_signed_in() {
		// Proves the role check's second operand on its own. (Note: the dev-profile
		// dummy admin carries BOTH ROLE_USER and ROLE_ADMIN — see DummyUserFilter —
		// so this mock shape pins the branch logic, not a real session fixture.)
		Mockito.when(authenticationFacade.isUser()).thenReturn(false);
		Mockito.when(authenticationFacade.isAdmin()).thenReturn(true);
		Mockito.when(testPlanService.currentUserHasPlansToList()).thenReturn(true);

		ResponseEntity<Void> response = controller.home();

		Assertions.assertEquals(HttpStatus.FOUND, response.getStatusCode());
		Assertions.assertEquals(URI.create("/plans.html"), response.getHeaders().getLocation());
	}

	@Test
	public void anonymous_visitor_is_redirected_to_the_login_page() {
		Mockito.when(authenticationFacade.isUser()).thenReturn(false);
		Mockito.when(authenticationFacade.isAdmin()).thenReturn(false);

		ResponseEntity<Void> response = controller.home();

		// FOUND (302) keeps the redirect temporary — a 301 would be cached by
		// browsers and keep redirecting a previously-anonymous visitor to
		// login.html after they authenticate.
		Assertions.assertEquals(HttpStatus.FOUND, response.getStatusCode());
		Assertions.assertEquals(URI.create("/login.html"), response.getHeaders().getLocation());
		Mockito.verifyNoInteractions(testPlanService);
	}

	@Test
	public void private_link_guest_is_redirected_to_the_login_page() {
		// In production a private-link session never reaches this controller for
		// "/" — the denyAll matcher in WebSecurityOidcLoginConfig is registered
		// first. This pins the defensive posture should the chain ordering ever
		// change: a guest carries ROLE_USER (see PrivateLinkUserDetailsService) and
		// the principal of whoever shared the link, so without a check of its own
		// the controller would answer for that person's plans.
		Mockito.when(authenticationFacade.isPrivateLinkUser()).thenReturn(true);
		Mockito.lenient().when(authenticationFacade.isUser()).thenReturn(true);

		ResponseEntity<Void> response = controller.home();

		Assertions.assertEquals(URI.create("/login.html"), response.getHeaders().getLocation());
		Mockito.verifyNoInteractions(testPlanService);
	}

	@Test
	public void root_and_legacy_index_html_share_the_same_handler() throws NoSuchMethodException {
		GetMapping mapping = HomeController.class.getDeclaredMethod("home").getAnnotation(GetMapping.class);

		Assertions.assertNotNull(mapping, "home() must carry the @GetMapping annotation");
		Assertions.assertTrue(Arrays.asList(mapping.value()).containsAll(Arrays.asList("/", "/index.html")),
			"Both / and /index.html must map to the same auth-aware handler");
	}
}
