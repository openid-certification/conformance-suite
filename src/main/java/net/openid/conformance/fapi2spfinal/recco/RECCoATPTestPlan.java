package net.openid.conformance.fapi2spfinal.recco;

import net.openid.conformance.plan.PublishTestPlan;
import net.openid.conformance.plan.TestPlan;
import net.openid.conformance.testmodule.TestModule;
import net.openid.conformance.variant.FAPI2FinalOPProfile;
import net.openid.conformance.variant.VariantSelection;

import java.util.List;

@PublishTestPlan(
	testPlanName = "recco-atp-test-plan",
	displayName = "RECCo: ATP (Relying Party) test plan (alpha version - spike, incomplete - not part of certification program)",
	summary = "Tests an ATP (Accredited Third Party) against the RECCo Security Profile. The suite plays both the CCS " +
		"(authorization server) and the EDH (resource server). The RECCo profile fixes private_key_jwt client " +
		"authentication, signed request objects at PAR, rich authorization requests and MTLS sender-constrained tokens; " +
		"the client type decides whether the ATP requests an ID token.",
	shortName = "Alpha",
	certifiable = false,
	alpha = true,
	profile = TestPlan.ProfileNames.reccoAtpTest,
	specFamily = TestPlan.SpecFamilyNames.recco,
	specVersion = TestPlan.SpecVersionNames.reccoAlpha
)
public class RECCoATPTestPlan implements TestPlan {

	// SPIKE: only ATP-1 so far. The applicable FAPI2 client tests from
	// FAPI2MessageSigningFinalClientTestPlan.testModules are to be added once each is checked under the recco profile.
	public static final List<Class<? extends TestModule>> testModules = List.of(
		RECCoATPHappyPathTest.class,
		RECCoATPGrantRevokedTest.class
	);

	@Override
	public List<ModuleListEntry> testModulesWithVariants() {
		return List.of(
			new ModuleListEntry(testModules, List.of(new Variant(FAPI2FinalOPProfile.class, "recco")))
		);
	}

	@Override
	public List<String> certificationProfileName(VariantSelection variant) {
		return List.of("RECCo ATP");
	}
}
