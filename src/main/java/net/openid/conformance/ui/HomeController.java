package net.openid.conformance.ui;

import io.swagger.v3.oas.annotations.Hidden;
import net.openid.conformance.info.TestPlanService;
import net.openid.conformance.security.AuthenticationFacade;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import java.net.URI;

/**
 * Auth-aware home routing: {@code /} and the legacy {@code /index.html} resolve to the
 * plans home for authenticated users, to the page that schedules a test for those whose
 * plans home would be empty, and to the login page for anonymous visitors, via a server-side
 * temporary redirect.
 *
 * <p>This replaces the unconditional {@code addViewControllers} redirects (formerly in
 * {@code ApplicationConfig}) that sent everyone to {@code /plans.html}. Logged-out
 * visitors land on the login page instead, which carries "browse without signing in"
 * links into the public {@code ?public=true} listing views. Existing bookmarks of
 * {@code /} and {@code /index.html} keep resolving, and the OIDC/OTT login flows keep
 * working, because both paths still answer with a redirect rather than disappearing.</p>
 *
 * <p>Load-bearing details:</p>
 * <ul>
 * <li>A login that was not started from some other page ends here: {@code LoginReturnTo}
 * falls back to {@code /}, and sends a login that would have ended on the user's own plans
 * listing here as well. That makes this the one place that decides where such a login
 * lands.</li>
 * <li>An admin's plans home shows everyone's plans, so it is empty only when nobody has
 * created one.</li>
 * <li>{@code /plans.html} itself never redirects: a user without plans can still open it, and
 * finds the way to the published plans there.</li>
 * <li>The redirect must stay temporary (302/303, never 301). A permanent redirect would
 * be cached by browsers and keep sending a previously-anonymous visitor to
 * {@code /login.html} after they authenticate, or a user to the scheduling page after
 * they have created plans.</li>
 * <li>Private-link (OTT guest) sessions never reach this controller for {@code /}: the
 * private-link denyAll matcher in {@code WebSecurityOidcLoginConfig} is registered before
 * the listing permitAll block and first-match-wins. Defensively, they go to the login page
 * here too: such a session carries {@code ROLE_USER} and the principal of whoever shared the
 * link, so it would otherwise be answered for that person's plans.</li>
 * <li>The redirect targets are hardcoded literals on purpose. Never derive the target
 * from request input (e.g. a {@code next}/{@code redirect} query parameter) — that would
 * open an open-redirect vector on the site root.</li>
 * </ul>
 */
@Hidden // internal endpoint, not part of the documented REST API
@Controller
public class HomeController {

	@Autowired
	private AuthenticationFacade authenticationFacade;

	@Autowired
	private TestPlanService testPlanService;

	@GetMapping({"/", "/index.html"})
	public ResponseEntity<Void> home() {
		return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(target())).build();
	}

	private String target() {
		boolean signedIn = authenticationFacade.isUser() || authenticationFacade.isAdmin();
		if (!signedIn || authenticationFacade.isPrivateLinkUser()) {
			return "/login.html";
		}
		return testPlanService.currentUserHasPlansToList() ? "/plans.html" : "/schedule-test.html";
	}
}
