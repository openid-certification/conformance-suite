package net.openid.conformance.info;

import com.google.common.collect.ImmutableMap;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.result.UpdateResult;
import net.openid.conformance.CollapsingGsonHttpMessageConverter;
import net.openid.conformance.info.Plan.Module;
import net.openid.conformance.pagination.PaginationRequest;
import net.openid.conformance.pagination.PaginationResponse;
import net.openid.conformance.security.AuthenticationFacade;
import net.openid.conformance.sharing.SharedAsset;
import net.openid.conformance.variant.VariantSelection;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.SliceImpl;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.IndexInfo;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.TextCriteria;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.SortedMap;
import java.util.TreeMap;

@Service
public class DBTestPlanService implements TestPlanService {

	public static final String COLLECTION = "TEST_PLAN";

	/** The fields the scoping of a listing is expressed with, which a filter may not touch. */
	private static final Set<String> SCOPING_FIELDS = Set.of("owner", "publish");

	@Value("${fintechlabs.version}")
	private String version;

	@Autowired
	private MongoTemplate mongoTemplate;

	@Autowired
	private PlanRepository plans;

	@Autowired
	private AuthenticationFacade authenticationFacade;

	private Gson gson = CollapsingGsonHttpMessageConverter.getDbObjectCollapsingGson();

	/**
	 * @param planId
	 * @param testName
	 * @param variant
	 * @param id
	 */
	@Override
	public void updateTestPlanWithModule(String planId, String testName, VariantSelection variant, String id) {

		Criteria criteria = new Criteria();
		criteria.and("_id").is(planId);

		Query query = new Query(criteria);

		Update update = new Update();
		update.push("modules.$[module].instances", id);
		Criteria updateCriteria = new Criteria();
		if (variant != null) {
			variant.getVariant().forEach((name, value) -> {
				updateCriteria.and("module.variant."+name).is(value);
			});
		}
		updateCriteria.and("module.testModule").is(testName);
		update.filterArray(updateCriteria);

		var result = mongoTemplate.updateFirst(query, update, COLLECTION);
		if (result.getModifiedCount() != 1) {
			throw new RuntimeException("failed to add module '%s'('%s') to test plan id '%s' - modifiedCount=%d".formatted(
				testName, variant != null ? variant.toString() : "variant=null", planId, result.getModifiedCount()));
		}
	}

	@Override
	public void createTestPlan(String id, String planName, VariantSelection variant, JsonObject config, String description, List<String> certificationProfileName, List<Plan.Module> testModules, String summary, String publish) {

		ImmutableMap<String, String> owner = authenticationFacade.getPrincipal();

		plans.save(new Plan(
				id,
				planName,
				variant,
				config,
				Instant.now(),
				owner,
				description, // for the specific instance
				certificationProfileName,
				testModules,
				version,
				summary, // from the plan definition
				publish));
	}

	@Override
	public List<String> getTestPlanTestIds(String id) {
		Plan plan = getTestPlan(id);
		if (plan == null) {
			return new ArrayList<String>();
		}

		return plan.getModules().stream()
			.flatMap(module -> module.getInstances().stream())
			.collect(Collectors.toList());
	}

	@Override
	public Plan getTestPlan(String id) {

		if (!authenticationFacade.isAdmin()) {
			ImmutableMap<String, String> owner = authenticationFacade.getPrincipal();
			Plan plan = plans.findByIdAndOwner(id, owner).orElse(null);

			if (plan != null && authenticationFacade.isPrivateLinkUser()) {
				// Reject plans other than that referenced in the shared asset.
				SharedAsset sharedAsset = authenticationFacade.getPrivateOneTimeToken().getSharedAsset();
				if (sharedAsset == null || ! sharedAsset.getPlanId().equals(id)) {
					plan = null;
				}
			}

			return plan;
		} else {
			return plans.findById(id).orElse(null);
		}
	}

	@Override
	public PublicPlan getPublicPlan(String id) {

		return plans.findByIdPublic(id).orElse(null);
	}

	@Override
	public void attachLatestRuns(List<Module> modules, boolean publicOnly) {

		if (modules == null) {
			return;
		}
		Set<String> latest = modules.stream()
				.map(DBTestPlanService::latestInstance)
				.filter(Objects::nonNull)
				.collect(Collectors.toSet());
		if (latest.isEmpty()) {
			return;
		}

		Map<String, String> owner = publicOnly || authenticationFacade.isAdmin() || authenticationFacade.isPrivateLinkUser()
				? null : authenticationFacade.getPrincipal();
		Query query = new Query(latestRunsCriteria(latest, publicOnly, owner));
		query.fields().include("status", "result");

		Map<String, Document> runs = new HashMap<>();
		for (Document run : mongoTemplate.find(query, Document.class, DBTestInfoService.COLLECTION)) {
			runs.put(String.valueOf(run.get("_id")), run);
		}
		applyLatestRuns(modules, runs);
	}

	/**
	 * Which of these runs the caller may be shown, by the rules {@code GET /api/info/{id}}
	 * applies to one run: a public reader only published runs, and a user only the runs they
	 * own. A run an admin started in someone else's plan belongs to the admin, so the plan's
	 * owner is shown no status for it, as they cannot open its log either.
	 *
	 * @param runs       the ids of the latest runs of a plan's modules
	 * @param publicOnly whether the caller reads the plan as published data
	 * @param owner      the user the runs must belong to, or null when that is not what limits
	 *                   the caller: a public reader, an admin, or a private-link viewer, who may
	 *                   see every run of the plan shared with them
	 * @return criteria matching those of the runs the caller may be shown
	 */
	static Criteria latestRunsCriteria(Set<String> runs, boolean publicOnly, Map<String, String> owner) {
		Criteria criteria = Criteria.where("_id").in(runs);
		if (publicOnly) {
			return new Criteria().andOperator(criteria, published());
		}
		return owner == null ? criteria : criteria.and("owner").is(owner);
	}

	/**
	 * @param module a plan module
	 * @return the id of its latest run, or null if it has never run
	 */
	public static String latestInstance(Module module) {
		List<String> instances = module.getInstances();
		return instances == null || instances.isEmpty() ? null : instances.get(instances.size() - 1);
	}

	/**
	 * @param modules the modules of a plan
	 * @param runs    test id to the test document's {@code status} and {@code result}, for the
	 *                latest runs that could be found
	 */
	static void applyLatestRuns(List<Module> modules, Map<String, Document> runs) {
		for (Module module : modules) {
			String id = latestInstance(module);
			Document run = id == null ? null : runs.get(id);
			if (run != null) {
				module.setLatestRun(run.getString("status"), run.getString("result"));
			}
		}
	}

	@Override
	public JsonObject getModuleConfig(String planId, String moduleName) {
		Plan testPlan = getTestPlan(planId);

		List<Plan.Module> modules = testPlan.getModules();

		boolean found = false;

		for (Plan.Module module : modules)
		{
			if (module.getTestModule().equals(moduleName)) {
				found = true;
			}
		}

		if (!found) {
			// the user has asked to create a module that isn't part of the plan
			return null;
		}

		Document dbConfig = testPlan.getConfig();

		String json = gson.toJson(dbConfig);

		JsonObject config = JsonParser.parseString(json).getAsJsonObject();

		if (config.has("override")) {
			JsonObject override = config.getAsJsonObject("override");
			config.remove("override");
			if (override.has(moduleName)) {
				// Move all the overridden elements up into the configuration
				JsonObject overrides = override.getAsJsonObject(moduleName);
				for (Map.Entry<String, JsonElement> entry : overrides.entrySet()) {
					config.add(entry.getKey(), entry.getValue());
				}
			}
		}

		return config;
	}

	@Override
	public PaginationResponse<Plan> getPaginatedPlansForCurrentUser(PaginationRequest page, PlanListFilter filter,
																	PlanOwner owner) {

		Map<String, String> principal = authenticationFacade.isAdmin() ? null : authenticationFacade.getPrincipal();

		if (!filter.isEmpty() || owner != null) {
			Criteria scope = ownerScope(principal, owner);
			return page.getSliceResponse((search, pageable) ->
					findSlice(scope, filter, search, pageable, Plan.class));
		}
		if (principal != null) {
			return page.getSliceResponse(
					p -> plans.findAllByOwnerAsSlice(principal, p),
					(s, p) -> plans.findAllByOwnerSearchAsSlice(principal, s, p));
		}
		return page.getSliceResponse(
				p -> plans.findAllAsSlice(p),
				(s, p) -> plans.findAllSearchAsSlice(s, p));
	}

	@Override
	public boolean currentUserHasPlansToList() {
		return mongoTemplate.exists(
				anyPlanToListQuery(authenticationFacade.isAdmin() ? null : authenticationFacade.getPrincipal()), COLLECTION);
	}

	/**
	 * The listing's own scope, with {@code owner.sub} named as well so that the {@code owner.sub}
	 * index serves it (see {@link #createIndexes}). The listing gets by without, as it stops at a
	 * full page; for a user who has no plans there is nothing to stop at.
	 *
	 * @param principal whose plans the caller may see at all, or null for an admin, who may see
	 *                  everyone's
	 * @return the query matching every plan the caller's unfiltered listing shows
	 */
	static Query anyPlanToListQuery(Map<String, String> principal) {
		return principal == null ? new Query()
				: new Query(ownerScope(principal, new PlanOwner(principal.get("sub"), principal.get("iss"))));
	}

	/**
	 * The criteria that decide which plans a listing may show at all. Narrowing to an
	 * {@code owner} is expressed <b>here</b> rather than in {@link PlanListFilter}, because
	 * {@code owner} is one of the {@link #SCOPING_FIELDS} a filter may never touch - see
	 * {@link #rejectScopingFields}. Doing it here also means it cannot widen anything: for
	 * anyone but an admin the caller's own principal is still required, so naming another
	 * owner lists nothing rather than that owner's plans.
	 *
	 * @param principal whose plans the caller may see at all, or null for an admin, who may
	 *                  see everyone's
	 * @param owner     the account the caller asked to narrow to, or null. Both halves of it
	 *                  are matched, because a {@code sub} names an account only within the
	 *                  issuer that minted it - see {@link PlanOwner}
	 * @return those criteria, or null when an admin asked for no narrowing and so may see
	 *         every plan
	 */
	static Criteria ownerScope(Map<String, String> principal, PlanOwner owner) {

		Criteria mine = principal == null ? null : Criteria.where("owner").is(principal);
		Criteria asked = owner == null ? null : owner.toCriteria();

		if (mine == null) {
			return asked;
		}
		if (asked == null) {
			return mine;
		}
		// $and rather than one document, because both clauses are about the owner field and
		// merging them would silently drop one
		return new Criteria().andOperator(mine, asked);
	}

	@Override
	public PaginationResponse<PublicPlan> getPaginatedPublicPlans(PaginationRequest page, PlanListFilter filter,
																	PlanOwner owner) {

		if (!filter.isEmpty() || owner != null) {
			Criteria scope = owner == null ? published()
					: new Criteria().andOperator(published(), owner.toCriteria());
			return page.getSliceResponse((search, pageable) ->
					findSlice(scope, filter, search, pageable, PublicPlan.class));
		}
		return page.getSliceResponse(
				p -> plans.findAllPublicAsSlice(p),
				(s, p) -> plans.findAllPublicSearchAsSlice(s, p));
	}

	/**
	 * Runs a filtered listing. Results are read through {@code Plan} as {@code type}, so a
	 * listing is projected in the database to the fields that listing may show - a public
	 * listing asks for {@link PublicPlan}, which has no owner and no configuration, exactly as
	 * the repository query it stands in for.
	 *
	 * @param scope    the criteria that decide what the caller may see at all, or null for an
	 *                 admin, who may see everything
	 * @param filter   the narrowing the caller asked for
	 * @param search   the quoted term to text search for, or null
	 * @param pageable the page to return
	 * @param type     the projection to read the results as
	 * @return that page, knowing whether there is another one after it
	 */
	private <T> Slice<T> findSlice(Criteria scope, PlanListFilter filter, String search, Pageable pageable, Class<T> type) {

		List<T> results = mongoTemplate.query(Plan.class)
				.inCollection(COLLECTION)
				.as(type)
				.matching(listingQuery(scope, filter, search, pageable))
				.all();

		return slice(results, pageable);
	}

	/**
	 * @param results  one page of results, plus the one extra entry {@link #listingQuery} asked
	 *                 for
	 * @param pageable the page they were fetched for
	 * @return the page itself, knowing whether there is another one after it - which is how
	 *         Spring Data builds a slice too, so that no count query is ever run
	 */
	static <T> Slice<T> slice(List<T> results, Pageable pageable) {

		boolean hasNext = results.size() > pageable.getPageSize();

		return new SliceImpl<>(hasNext ? results.subList(0, pageable.getPageSize()) : results, pageable, hasNext);
	}

	/**
	 * @return criteria matching the plans anyone may see, published either as a summary or in
	 *         full; a new instance every time, because criteria are mutable
	 */
	static Criteria published() {
		return Criteria.where("publish").in("summary", "everything");
	}

	/**
	 * @return the query of a filtered listing: the filter, the text search, and the scoping
	 *         criteria last, ordered and paged as asked, fetching one entry more than the page
	 */
	static Query listingQuery(Criteria scope, PlanListFilter filter, String search, Pageable pageable) {

		Query query = new Query(listingCriteria(scope, filter));

		if (search != null) {
			// the term arrives quoted, so this is the same $text search the unfiltered listing
			// runs through PlanRepository. Added to the query rather than composed above,
			// because TextCriteria is not a Criteria and andOperator takes only those
			query.addCriteria(TextCriteria.forDefaultLanguage().matching(search));
		}

		query.with(pageable);
		query.limit(pageable.getPageSize() + 1);

		return query;
	}

	/**
	 * What the caller may see at all, narrowed by what they asked for.
	 *
	 * <p>Composed with {@code $and} rather than by adding each part to a {@link Query}. Adding
	 * them merges their documents, which cannot express two clauses about one field and refuses
	 * outright when two parts are about no single field: a filter's criteria and the two-clause
	 * scope of somebody asking for another owner's plans are both keyed on null, so a listing
	 * that had both threw {@code InvalidMongoDbApiUsageException} - a 500 for anyone but an
	 * admin following a filtered link that names an owner. {@code $and} composes anything with
	 * anything, and can only narrow, so scoping still wins whatever a filter asks for.
	 *
	 * @param scope  what the caller may see at all, or null for an admin who may see everything
	 * @param filter the narrowing the caller asked for
	 * @return those criteria; matches everything when there is nothing to narrow by
	 */
	static Criteria listingCriteria(Criteria scope, PlanListFilter filter) {

		List<Criteria> parts = new ArrayList<>();

		if (!filter.isEmpty()) {
			Criteria criteria = filter.toCriteria();
			rejectScopingFields(criteria.getCriteriaObject());
			parts.add(criteria);
		}
		if (scope != null) {
			parts.add(scope);
		}

		// one part on its own, so an ordinary listing keeps the plain query shape it always had
		return switch (parts.size()) {
			case 0 -> new Criteria();
			case 1 -> parts.get(0);
			default -> new Criteria().andOperator(parts.toArray(new Criteria[0]));
		};
	}

	/**
	 * The same thing as a query document, for a caller that wants the set of plans rather than a
	 * page of them - the bulk delete counts and deletes them - and so has nothing to do with the
	 * sorting, skipping and limiting {@link #listingQuery} applies.
	 *
	 * @param scope  what the caller may see at all, or null for an admin
	 * @param filter the narrowing the caller asked for
	 * @param search the quoted term to text search for, or null
	 * @return that document
	 */
	static Document listingDocument(Criteria scope, PlanListFilter filter, String search) {

		Document document = new Document(listingCriteria(scope, filter).getCriteriaObject());

		if (search != null) {
			// $text is only allowed at the top level of a query (or directly inside an $and),
			// so it is merged in here rather than composed into the criteria above
			document.putAll(TextCriteria.forDefaultLanguage().matching(search).getCriteriaObject());
		}

		return document;
	}

	/**
	 * A listing filter narrows a listing; it may never have an opinion on the fields that
	 * decide whose plans are listed. No {@link PlanListFilter} can produce one today - this is
	 * here so that a filter that grows a new field can never quietly become a way to widen a
	 * listing, given that the merge of criteria documents cannot report a collision itself.
	 *
	 * @param criteria the filter's criteria
	 * @throws IllegalStateException if it touches a field the scoping is expressed with
	 */
	static void rejectScopingFields(Document criteria) {
		for (String field : SCOPING_FIELDS) {
			if (criteria.containsKey(field)) {
				throw new IllegalStateException(
						"a plan listing filter must not filter on '" + field + "', which is what scopes the listing");
			}
		}
	}

	@Override
	public boolean publishTestPlan(String id, String publish) {

		Criteria criteria = new Criteria();
		criteria.and("_id").is(id);

		if (!authenticationFacade.isAdmin()) {
			criteria.and("owner").is(authenticationFacade.getPrincipal());
		}

		if (publish == null) {
			if (!authenticationFacade.isAdmin()) {
				// Only admins may un-publish
				criteria.and("publish").is(null);
			}
		} else if (publish.equals("summary")) {
			if (!authenticationFacade.isAdmin()) {
				// Non-admins may only increase publish-level
				criteria.and("publish").in(null, "summary");
			}
		} else if (publish.equals("everything")) {
			// OK
		} else {
			// Invalid publish value
			return false;
		}

		Query query = new Query(criteria);
		Update update = new Update();
		update.set("publish", publish);

		UpdateResult result = mongoTemplate.updateFirst(query, update, COLLECTION);

		if (result.getMatchedCount() == 0) {
			return false;
		}

		// We need to update all the latest test results (if possible) as well

		// The goal of the mess below is to get the last value in each of the
		// "instances" arrays for the modules in this plan.

		Object testModules = mongoTemplate.getCollection(COLLECTION)
				.find(new Document("_id", id))
				.first()
				.get("modules");

		Object[] latestTestIds = ((List<?>) testModules)
				.stream()
				.map(mod -> (List<?>) ((Map<?,?>) mod).get("instances"))
				.filter(x -> !x.isEmpty())
				.map(x -> x.get(x.size() - 1))
				.toArray();

		// And now we plug the values back into a separate query in true
		// no-SQL fashion.

		criteria = new Criteria();
		criteria.and("_id").in(latestTestIds);
		criteria.and("planId").is(id);

		if (!authenticationFacade.isAdmin()) {
			criteria.and("owner").is(authenticationFacade.getPrincipal());
		}

		query = new Query(criteria);

		// We can use the same update object
		mongoTemplate.updateMulti(query, update, DBTestInfoService.COLLECTION);

		return true;
	}

	@Override
	public boolean changeTestPlanImmutableStatus(String id, Boolean immutable) {

		Criteria criteria = new Criteria();
		criteria.and("_id").is(id);

		if (!authenticationFacade.isAdmin()) {
			criteria.and("owner").is(authenticationFacade.getPrincipal());
		}

		if (immutable == null || !immutable) {
			if (!authenticationFacade.isAdmin()) {
				// Only admins may make it mutable again
				criteria.and("immutable").ne(Boolean.TRUE);
			}
		}

		Query query = new Query(criteria);
		Update update = new Update();
		update.set("immutable", immutable);

		UpdateResult result = mongoTemplate.updateFirst(query, update, COLLECTION);

		if (result.getMatchedCount() == 0) {
			return false;
		}
		return true;
	}

	@Override
	public VariantSelection getTestPlanVariant(String planId) {
		Plan testPlan = getTestPlan(planId);

		if (testPlan != null) {

			return testPlan.getVariant();
		}

		return null;
	}

	@Override
	public void createIndexes(){
		// Drop any existing wildcard text index.
		//
		// This is required for the migration to a more targeted compound index.
		for (IndexInfo index: mongoTemplate.indexOps(COLLECTION).getIndexInfo()) {
			if (index.getName().equals("$**_text")) {
				mongoTemplate.indexOps(COLLECTION).dropIndex(index.getName());
				break;
			}
		}

		MongoCollection<Document> collection = mongoTemplate.getCollection(COLLECTION);

		SortedMap<String, Object> sortedMap = new TreeMap<>();
		sortedMap.put("planName", "text");
		sortedMap.put("description", "text");
		sortedMap.put("certificationProfileName", "text");

		collection.createIndex(new Document(sortedMap));

		// Drill-down listing filters: plans of one plan name over a period, and by period alone.
		collection.createIndex(new Document("planName", 1).append("started", -1));
		collection.createIndex(new Document("started", -1));

		// An ADMIN listing (or deleting) one account's plans over a period - `?owner=<sub>`.
		// Measured against a copy of production, where one owner has 57,845 plans older than a
		// year: counting them went from 7.4 seconds to 16 milliseconds, and the whole bulk-delete
		// preview from 12.2 seconds to 1.4. Costs 18 MB on a 2.5 GB collection.
		//
		// It does NOT serve the ordinary "my plans" listing, which scopes on the whole `owner`
		// sub-document rather than on `owner.sub` (see ownerScope) and so cannot use this index;
		// that listing rides `started` and stops at a page, which is why it has never needed one.
		//
		// It does serve currentUserHasPlansToList, which runs for every login that ends on `/`.
		collection.createIndex(new Document("owner.sub", 1).append("started", -1));
	}

	@Override
	public void deleteMutableTestPlan(String id) {
		Optional<Plan> maybePlan;
		if (!authenticationFacade.isAdmin()) {
			maybePlan = plans.findByIdAndOwner(id, authenticationFacade.getPrincipal());
		} else {
			maybePlan = plans.findById(id);
		}

		if(maybePlan.isEmpty()) {
			return;
		}

		Plan plan = maybePlan.get();
		if(plan.getImmutable() != null && plan.getImmutable()) {
			return;
		}

		plans.deleteById(id);
	}
}
