package net.openid.conformance.info;

import com.google.gson.JsonObject;
import net.openid.conformance.pagination.PaginationRequest;
import net.openid.conformance.pagination.PaginationResponse;
import net.openid.conformance.variant.VariantSelection;

import java.util.List;

public interface TestPlanService {

	/**
	 * @param variant Variant overrides for this test module, i.e. excluding those stored in the plan object
	 */
	void updateTestPlanWithModule(String planId, String testName, VariantSelection variant, String id);

	void createTestPlan(String id, String planName, VariantSelection variant, JsonObject config, String description, List<String> certificationProfileName, List<Plan.Module> testModules, String summary, String publish);

	/**
	 * Returns the test ids associated with the plan id
	 * @param id
	 * @return
	 */
	List<String> getTestPlanTestIds(String id);

	/**
	 * @param id
	 * @return
	 */
	Plan getTestPlan(String id);

	/**
	 * Returns the configuration to be used for a module of a given name
	 * @param planId
	 * @param moduleName
	 * @return
	 */
	JsonObject getModuleConfig(String planId, String moduleName);

	/**
	 * Lists the plans the current user may see: all of them for an admin, their own
	 * otherwise.
	 *
	 * @param page   the page to return
	 * @param filter the narrowing asked for within that scoping
	 */
	PaginationResponse<Plan> getPaginatedPlansForCurrentUser(PaginationRequest page, PlanListFilter filter, PlanOwner owner);

	/**
	 * @return whether {@link #getPaginatedPlansForCurrentUser} has anything to list for the current
	 *         user: any plan at all for an admin, one of their own otherwise
	 */
	boolean currentUserHasPlansToList();

	/**
	 * Lists the published plans, which anyone may see.
	 *
	 * @param page   the page to return
	 * @param filter the narrowing asked for within that scoping
	 */
	PaginationResponse<PublicPlan> getPaginatedPublicPlans(PaginationRequest page, PlanListFilter filter, PlanOwner owner);

	/**
	 * @param id
	 */
	PublicPlan getPublicPlan(String id);

	/**
	 * Attach to every module the status and result of its latest run, looked up for all of them
	 * in one query. A module that has never run, or whose latest run cannot be found (deleted,
	 * or not published when {@code publicOnly}), is left without.
	 *
	 * @param modules    the modules of a plan the caller has already been allowed to see
	 * @param publicOnly whether to show only the runs a public reader could open
	 */
	void attachLatestRuns(List<Plan.Module> modules, boolean publicOnly);

	/**
	 * Sets published status of test plan and latest tests
	 * @param id Plan ID
	 * @param publish Publish status: null (unpublish), "summary" or "everything"
	 * @return true for success; false if not allowed
	 */
	boolean publishTestPlan(String id, String publish);

	/**
	 * Changes plan immutable status
	 * @param id Plan ID
	 * @param immutable
	 * @return true for success; false if not allowed
	 */
	boolean changeTestPlanImmutableStatus(String id, Boolean immutable);

	/**
	 * Gets the test variant to apply for all tests in the the plan
	 * @param planId Plan ID
	 */
	VariantSelection getTestPlanVariant(String planId);

	void createIndexes();

	/**
	 * Delete a mutable plan
	 * @param id Plan ID
	 */
	void deleteMutableTestPlan(String id);
}
