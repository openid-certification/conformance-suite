package net.openid.conformance.fapi2spfinal.recco;

import net.openid.conformance.plan.PublishTestPlan;
import net.openid.conformance.plan.TestPlan;
import net.openid.conformance.testmodule.TestModule;
import net.openid.conformance.variant.VariantSelection;

import java.util.List;

@PublishTestPlan(
	testPlanName = "recco-edh-test-plan",
	displayName = "RECCo: EDH (resource server) test plan (alpha version - spike, incomplete - not part of certification program)",
	summary = "Tests an EDH (Energy Data Holder) against the RECCo Security Profile. The suite plays the ATP, using a " +
		"test client; the CCS issues the tokens and is not under test.",
	shortName = "Alpha",
	certifiable = false,
	alpha = true,
	profile = TestPlan.ProfileNames.reccoEdhTest,
	specFamily = TestPlan.SpecFamilyNames.recco,
	specVersion = TestPlan.SpecVersionNames.reccoAlpha
)
public class RECCoEDHTestPlan implements TestPlan {

	public static final List<Class<? extends TestModule>> testModules = List.of(
		RECCoEDHHappyPathTest.class
	);

	@Override
	public List<ModuleListEntry> testModulesWithVariants() {
		return List.of(new ModuleListEntry(testModules, List.of()));
	}

	@Override
	public List<String> certificationProfileName(VariantSelection variant) {
		return List.of("RECCo EDH");
	}
}
