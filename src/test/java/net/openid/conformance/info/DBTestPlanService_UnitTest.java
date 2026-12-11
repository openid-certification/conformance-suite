package net.openid.conformance.info;

import com.google.common.collect.ImmutableMap;
import net.openid.conformance.security.AuthenticationFacade;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The listing query built for {@code GET /api/plan}. Everything asserted here is decided
 * without touching a database.
 */
class DBTestPlanService_UnitTest {

	private static final PlanListFilter NO_FILTER = new PlanListFilter(null, Map.of(), null, null, null, null);

	private static final Map<String, String> OWNER = Map.of("sub", "developer", "iss", "https://developer.com");

	/** Another account entirely, as {@code ?owner=&owner_iss=} names one. */
	private static final PlanOwner ASKED = new PlanOwner("somebody-else", "https://gitlab.com");

	private static final Pageable SECOND_PAGE = PageRequest.of(1, 10, Sort.by(Sort.Order.desc("started")));

	@Test
	void anAdminWithoutFiltersQueriesTheWholeCollection() {
		Query query = DBTestPlanService.listingQuery(null, NO_FILTER, null, SECOND_PAGE);

		assertThat(query.getQueryObject()).isEmpty();
		assertThat(query.getSortObject()).isEqualTo(new Document("started", -1));
		assertThat(query.getSkip()).isEqualTo(10);
		// one more than the page, which is how the slice knows there is a next page
		assertThat(query.getLimit()).isEqualTo(11);
	}

	@Test
	void theScopingCriteriaAreKept() {
		Query owned = DBTestPlanService.listingQuery(Criteria.where("owner").is(OWNER), NO_FILTER, null, SECOND_PAGE);
		Query published = DBTestPlanService.listingQuery(DBTestPlanService.published(), NO_FILTER, null, SECOND_PAGE);

		assertThat(owned.getQueryObject()).isEqualTo(new Document("owner", OWNER));
		assertThat(published.getQueryObject())
			.isEqualTo(new Document("publish", new Document("$in", List.of("summary", "everything"))));
	}

	@Test
	void theFilterNarrowsWithinTheScoping() {
		PlanListFilter filter = new PlanListFilter(Set.of("fapi-ciba-id1-test-plan"),
			Map.of("fapi_profile", "openbanking_brazil"), null, null, "2026-06-01", "2026-07-01");

		Query query = DBTestPlanService.listingQuery(Criteria.where("owner").is(OWNER), filter, null, SECOND_PAGE);

		// $and, not one merged document: two parts that are each about no single field cannot
		// be merged, and $and can only ever narrow
		assertThat(query.getQueryObject()).isEqualTo(new Document("$and", List.of(
			new Document()
				.append("planName", "fapi-ciba-id1-test-plan")
				.append("variant.fapi_profile", "openbanking_brazil")
				.append("started", new Document("$gte", "2026-06-01").append("$lt", "2026-07-01")),
			new Document("owner", OWNER))));
	}

	@Test
	void searchingIsTheSameTextSearchTheUnfilteredListingUses() {
		PlanListFilter filter = new PlanListFilter(null, Map.of(), "FAPI-CIBA: Poll w/ MTLS", null, null, null);

		Query query = DBTestPlanService.listingQuery(DBTestPlanService.published(), filter, "\"ciba\"", SECOND_PAGE);

		// $text stays at the top level, where it is the only place Mongo allows it outside an $and
		assertThat(query.getQueryObject()).isEqualTo(new Document()
			.append("$and", List.of(
				new Document("certificationProfileName", "FAPI-CIBA: Poll w/ MTLS"),
				new Document("publish", new Document("$in", List.of("summary", "everything")))))
			.append("$text", new Document("$search", "\"ciba\"")));
	}

	@Test
	void aFilterCollidingWithTheScopingListsNothingRatherThanTheOtherOne() {
		// no PlanListFilter can produce an owner or publish clause, so the collision is staged on
		// the one field both can name. Both clauses survive, so the listing is empty: asking for
		// a plan the scoping forbids answers nothing, rather than quietly answering with the
		// plan the scoping does allow, which is what merging the documents used to do
		PlanListFilter filter = new PlanListFilter(Set.of("some-other-plan"), Map.of(), null, null, null, null);

		Query query = DBTestPlanService.listingQuery(
			Criteria.where("planName").is("the-only-plan-you-may-see"), filter, null, SECOND_PAGE);

		assertThat(query.getQueryObject()).isEqualTo(new Document("$and", List.of(
			new Document("planName", "some-other-plan"),
			new Document("planName", "the-only-plan-you-may-see"))));
	}

	@Test
	void aFilterOnAScopingFieldIsRejected() {
		assertThatThrownBy(() -> DBTestPlanService.rejectScopingFields(new Document("owner", Map.of("sub", "someone"))))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("owner");
		assertThatThrownBy(() -> DBTestPlanService.rejectScopingFields(new Document("publish", "everything")))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("publish");

		assertThatCode(() -> DBTestPlanService.rejectScopingFields(new PlanListFilter(Set.of("a-plan"),
			Map.of("fapi_profile", "plain"), "a profile", true, "2026-06-01", "2026-07-01").toCriteria().getCriteriaObject()))
			.doesNotThrowAnyException();
	}

	@Test
	void aFullPageKnowsThereIsAnotherOneAndDoesNotShowTheEntryItPeekedAt() {
		Slice<String> slice = DBTestPlanService.slice(
			new ArrayList<>(List.of("a", "b", "c", "d", "e", "f", "g", "h", "i", "j", "k")), PageRequest.of(0, 10));

		assertThat(slice.hasNext()).isTrue();
		assertThat(slice.getContent()).hasSize(10).endsWith("j");
	}

	@Test
	void aPageThatIsNotFullIsTheLastOne() {
		Slice<String> slice = DBTestPlanService.slice(new ArrayList<>(List.of("a", "b")), PageRequest.of(0, 10));

		assertThat(slice.hasNext()).isFalse();
		assertThat(slice.getContent()).containsExactly("a", "b");

		assertThat(DBTestPlanService.slice(List.<String>of(), PageRequest.of(0, 10)).hasNext()).isFalse();
	}

	@Test
	void aFamilyWithoutAnyPlansListsNothing() {
		PlanListFilter filter = new PlanListFilter(Set.of(), Map.of(), null, null, null, null);

		Query query = DBTestPlanService.listingQuery(null, filter, null, SECOND_PAGE);

		assertThat(query.getQueryObject()).isEqualTo(new Document("planName", new Document("$in", List.of())));
	}

	@Test
	void anAdminWhoNarrowsToNoOwnerSeesEveryPlan() {
		assertThat(DBTestPlanService.ownerScope(null, null)).isNull();
	}

	@Test
	void anAdminCanNarrowAListingToOneOwner() {
		assertThat(DBTestPlanService.ownerScope(null, ASKED).getCriteriaObject())
			.isEqualTo(new Document("owner.sub", "somebody-else").append("owner.iss", "https://gitlab.com"));
	}

	@Test
	void narrowingToAnOwnerMatchesTheIssuerAsWellAsTheSub() {
		// a sub names an account only within the issuer that minted it, and this suite has
		// sixteen of them in production; the same scope drives the bulk delete, so a bare sub
		// would be the wrong account's plans being deleted
		Document criteria = DBTestPlanService.ownerScope(null, ASKED).getCriteriaObject();

		assertThat(criteria.keySet()).containsExactlyInAnyOrder("owner.sub", "owner.iss");
	}

	@Test
	void anyoneElseIsScopedToTheirOwnPlansAsBefore() {
		assertThat(DBTestPlanService.ownerScope(OWNER, null).getCriteriaObject())
			.isEqualTo(new Document("owner", new Document(OWNER)));
	}

	@Test
	void whetherAUserHasPlansToListIsAskedWithTheScopeOfTheirListingAndTheIndexedOwnerSub() {
		// the first clause is the listing's own, so the two can never disagree; the second is
		// what the owner.sub index serves, without which a user who has no plans costs a scan
		// of everyone's
		assertThat(DBTestPlanService.anyPlanToListQuery(OWNER).getQueryObject()).isEqualTo(new Document("$and", List.of(
			new Document("owner", new Document(OWNER)),
			new Document("owner.sub", "developer").append("owner.iss", "https://developer.com"))));
	}

	@Test
	void anAdminHasPlansToListAsSoonAsAnyoneHasCreatedOne() {
		assertThat(DBTestPlanService.anyPlanToListQuery(null).getQueryObject()).isEmpty();
	}

	@Test
	void aUserIsAskedAboutTheirOwnPlansAndAnAdminAboutEveryones() {
		MongoTemplate mongoTemplate = mock(MongoTemplate.class);
		AuthenticationFacade authenticationFacade = mock(AuthenticationFacade.class);
		DBTestPlanService service = new DBTestPlanService();
		ReflectionTestUtils.setField(service, "mongoTemplate", mongoTemplate);
		ReflectionTestUtils.setField(service, "authenticationFacade", authenticationFacade);
		when(authenticationFacade.getPrincipal()).thenReturn(ImmutableMap.copyOf(OWNER));
		// somebody has plans, but not this user
		when(mongoTemplate.exists(DBTestPlanService.anyPlanToListQuery(null), DBTestPlanService.COLLECTION)).thenReturn(true);

		assertThat(service.currentUserHasPlansToList()).isFalse();

		when(authenticationFacade.isAdmin()).thenReturn(true);
		assertThat(service.currentUserHasPlansToList()).isTrue();

		when(authenticationFacade.isAdmin()).thenReturn(false);
		when(mongoTemplate.exists(DBTestPlanService.anyPlanToListQuery(OWNER), DBTestPlanService.COLLECTION)).thenReturn(true);
		assertThat(service.currentUserHasPlansToList()).isTrue();
	}

	@Test
	void namingAnOwnerCannotWidenWhatAnyoneElseMaySee() {
		// both clauses survive, so asking for someone else's plans lists nothing at all rather
		// than listing theirs; merging them into one document would drop the caller's own
		Document criteria = DBTestPlanService.ownerScope(OWNER, ASKED).getCriteriaObject();

		assertThat(criteria).isEqualTo(new Document("$and", List.of(
			new Document("owner", new Document(OWNER)),
			new Document("owner.sub", "somebody-else").append("owner.iss", "https://gitlab.com"))));
	}

	@Test
	void anotherUserAskingForAnOwnerAlongsideAFilterIsStillJustAnEmptyListing() {
		// both ownerScope's two-clause form and a filter's criteria are keyed on null, and
		// Query.addCriteria refuses a second null key - so composing them has to be an $and
		PlanListFilter filter = new PlanListFilter(Set.of("a-plan"), Map.of(), null, null, null, null);

		Query query = DBTestPlanService.listingQuery(
			DBTestPlanService.ownerScope(OWNER, ASKED), filter, null, SECOND_PAGE);

		assertThat(query.getQueryObject()).isEqualTo(new Document("$and", List.of(
			new Document("planName", "a-plan"),
			new Document("$and", List.of(
				new Document("owner", new Document(OWNER)),
				new Document("owner.sub", "somebody-else").append("owner.iss", "https://gitlab.com"))))));
	}

	@Test
	void theLatestRunOfAModuleIsItsLastInstance() {
		assertThat(DBTestPlanService.latestInstance(module("m", "first", "second", "latest"))).isEqualTo("latest");
		assertThat(DBTestPlanService.latestInstance(module("m"))).isNull();
		assertThat(DBTestPlanService.latestInstance(new Plan.Module("m", Map.of(), null))).isNull();
	}

	@Test
	void eachModuleGetsTheStatusAndResultOfItsLatestRunWhenThatRunWasFound() {
		Plan.Module finished = module("finished", "old-run", "run-1");
		Plan.Module running = module("running", "run-2");
		Plan.Module neverRun = module("never-run");
		Plan.Module runGone = module("run-gone", "run-deleted");

		DBTestPlanService.applyLatestRuns(List.of(finished, running, neverRun, runGone), Map.of(
			"run-1", new Document("_id", "run-1").append("status", "FINISHED").append("result", "PASSED"),
			// the earlier run of the same module is not what the plan shows
			"old-run", new Document("_id", "old-run").append("status", "FINISHED").append("result", "FAILED"),
			"run-2", new Document("_id", "run-2").append("status", "RUNNING")));

		assertThat(finished.getStatus()).isEqualTo("FINISHED");
		assertThat(finished.getResult()).isEqualTo("PASSED");
		// a run that has no result yet is shown as such, not as an unknown run
		assertThat(running.getStatus()).isEqualTo("RUNNING");
		assertThat(running.getResult()).isNull();
		assertThat(neverRun.getStatus()).isNull();
		assertThat(neverRun.getResult()).isNull();
		assertThat(runGone.getStatus()).isNull();
		assertThat(runGone.getResult()).isNull();
	}

	@Test
	void aUserIsShownOnlyTheLatestRunsTheyOwn() {
		// an admin can start a run in someone else's plan, and that run is the admin's
		Document criteria = DBTestPlanService.latestRunsCriteria(Set.of("run-1"), false, OWNER).getCriteriaObject();

		assertThat(criteria).isEqualTo(new Document("_id", new Document("$in", Set.of("run-1")))
			.append("owner", OWNER));
	}

	@Test
	void anAdminOrPrivateLinkViewerIsShownEveryLatestRunOfThePlan() {
		Document criteria = DBTestPlanService.latestRunsCriteria(Set.of("run-1"), false, null).getCriteriaObject();

		assertThat(criteria).isEqualTo(new Document("_id", new Document("$in", Set.of("run-1"))));
	}

	@Test
	void aPublicReaderIsShownOnlyPublishedLatestRunsWhoeverOwnsThem() {
		Document criteria = DBTestPlanService.latestRunsCriteria(Set.of("run-1"), true, OWNER).getCriteriaObject();

		assertThat(criteria).isEqualTo(new Document("$and", List.of(
			new Document("_id", new Document("$in", Set.of("run-1"))),
			new Document("publish", new Document("$in", List.of("summary", "everything"))))));
	}

	private static Plan.Module module(String name, String... instances) {
		return new Plan.Module(name, Map.of(), List.of(instances));
	}
}
