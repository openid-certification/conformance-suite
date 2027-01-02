import { test, expect } from "@playwright/test";
import {
  setupCommonRoutes,
  setupFailFast,
  setupPlanStatusRoute,
  expectNoUnmockedCalls,
} from "./helpers/routes.js";
import { MOCK_PLAN_LIST, MOCK_PLAN_INFO } from "./fixtures/mock-plans.js";
import { MOCK_ADMIN_USER, MOCK_USER } from "./fixtures/mock-users.js";

/**
 * The admin-only bulk delete on plans.html: `DELETE /api/plan?<the filters the
 * listing is showing>`.
 *
 * The affordance deliberately lives in the row of filter chips, so it exists
 * only where the listing is already narrowed — which is also the one thing the
 * server insists on. These tests therefore drive the page with a filter in the
 * URL, which `plans.html` resolves into the component's `filters` property.
 *
 * Nothing here reaches a database: `/api/plan/delete-preview` and
 * `/api/plan/delete-status` are mocked, and the DELETE is asserted by what the
 * page *sent* — above all that `confirm` carries the number the dialog showed,
 * which is what stops a listing that moved from being deleted by mistake.
 */

const FILTERED_URL =
  "/plans.html?owner=104383237143811096540" +
  "&owner_iss=https%3A%2F%2Faccounts.google.com&to=2025-08-17";
const DELETE_BUTTON = "[data-testid='plan-bulk-delete']";
const CONFIRM_BUTTON = "[data-testid='plan-bulk-delete-confirm']";
const INCLUDE_PUBLISHED = "[data-testid='plan-bulk-delete-include-published']";
const SERVER_SEARCH = "[data-testid='plan-bulk-delete-server-search']";

/**
 * @param {import('@playwright/test').Page} page - The page under test.
 * @returns {Promise<void>} When the listing route is mocked.
 */
async function mockPlanRoute(page) {
  await page.route("**/api/plan?*", (route) => {
    if (route.request().method() !== "GET") return route.fallback();
    return route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify(MOCK_PLAN_LIST),
    });
  });
}

/**
 * @param {import('@playwright/test').Page} page - The page under test.
 * @param {object} preview - What the preview endpoint should answer.
 * @returns {Promise<void>} When it is mocked.
 */
async function mockPreview(page, preview) {
  await page.route("**/api/plan/delete-preview*", (route) =>
    route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify(preview),
    }),
  );
}

test.describe("plans.html — bulk delete", () => {
  test.beforeEach(async ({ page }) => {
    // must be first: Playwright matches routes in reverse registration order
    await setupFailFast(page);
  });

  test.afterEach(async ({ page }) => {
    expectNoUnmockedCalls(page);
  });

  test("is not offered to a non-admin, however filtered the listing is", async ({ page }) => {
    await setupCommonRoutes(page, { user: MOCK_USER });
    await setupPlanStatusRoute(page, MOCK_PLAN_LIST, MOCK_PLAN_INFO);
    await mockPlanRoute(page);

    await page.goto(FILTERED_URL);

    await expect(page.locator("[data-testid='plan-filters']")).toBeVisible();
    await expect(page.locator(DELETE_BUTTON)).toHaveCount(0);
  });

  test("is not offered to an admin when the listing is not narrowed", async ({ page }) => {
    await setupCommonRoutes(page, { user: MOCK_ADMIN_USER });
    await setupPlanStatusRoute(page, MOCK_PLAN_LIST, MOCK_PLAN_INFO);
    await mockPlanRoute(page);

    await page.goto("/plans.html");

    // no chips, so no chip row, so nothing to delete "these" of
    await expect(page.locator("[data-testid='plan-filters']")).toHaveCount(0);
    await expect(page.locator(DELETE_BUTTON)).toHaveCount(0);
  });

  test("shows what would go, then deletes it and reports progress", async ({ page }) => {
    await setupCommonRoutes(page, { user: MOCK_ADMIN_USER });
    await setupPlanStatusRoute(page, MOCK_PLAN_LIST, MOCK_PLAN_INFO);
    await mockPlanRoute(page);
    await mockPreview(page, {
      listed: 348585,
      deletable: 348583,
      kept: 2,
      published: 0,
      target: 100,
    });

    /** @type {Array<string>} */
    const deleteUrls = [];
    await page.route("**/api/plan?*", (route) => {
      if (route.request().method() !== "DELETE") return route.fallback();
      deleteUrls.push(route.request().url());
      return route.fulfill({
        status: 202,
        contentType: "application/json",
        body: JSON.stringify({
          state: "RUNNING",
          plans: 0,
          tests: 0,
          logEntries: 0,
          target: 100,
        }),
      });
    });

    let polls = 0;
    await page.route("**/api/plan/delete-status", (route) => {
      polls += 1;
      return route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify(
          polls === 1
            ? { state: "RUNNING", plans: 50, tests: 600, logEntries: 7000, target: 100 }
            : {
                state: "DONE",
                plans: 100,
                tests: 1200,
                logEntries: 14000,
                target: 100,
                startedAt: "2026-06-01T11:59:30Z",
                finishedAt: "2026-06-01T12:02:42Z",
              },
        ),
      });
    });

    await page.goto(FILTERED_URL);
    await page.locator(DELETE_BUTTON).click();

    // the dialog says what will go before anything does
    const counts = page.locator("[data-testid='plan-bulk-delete-counts']");
    await expect(counts).toContainText("348,585 plans match");
    await expect(counts).toContainText("100 will be deleted");
    await expect(counts).toContainText("2 are kept because they are immutable.");
    // none of what is kept is published, so there is nothing to offer
    await expect(page.locator(INCLUDE_PUBLISHED)).toHaveCount(0);
    await expect(page.locator(CONFIRM_BUTTON)).toContainText("Delete 100 plans");

    await page.locator(CONFIRM_BUTTON).click();

    // what was sent: the listing's own filters, the limit, and the number the
    // dialog had just shown
    await expect.poll(() => deleteUrls.length).toBe(1);
    const sent = new URL(deleteUrls[0]);
    expect(sent.searchParams.get("owner")).toBe("104383237143811096540");
    // both halves of the account, always: a sub names one only within its issuer, and a
    // bare sub would aim the delete at every issuer's user who happens to share it
    expect(sent.searchParams.get("owner_iss")).toBe("https://accounts.google.com");
    expect(sent.searchParams.get("to")).toBe("2025-08-17");
    expect(sent.searchParams.get("limit")).toBe("100");
    expect(sent.searchParams.get("confirm")).toBe("100");

    const progress = page.locator("[data-testid='plan-bulk-delete-progress']");
    await expect(progress).toContainText("Deleting");
    await expect(progress).toContainText("DONE", { timeout: 15000 });
    await expect(progress).toContainText("100");
    await expect(progress).toContainText("14,000");
    await expect(progress).toContainText("Took 3m 12s.");

    // and it STAYS: the dialog is the only report of what was deleted, so
    // refreshing the listing must not tear it down while it is being read
    await page.waitForTimeout(1000);
    await expect(progress).toBeVisible();
    await expect(progress).toContainText("DONE");
  });

  test("a search on its own is enough to delete by, and reaches both endpoints", async ({
    page,
  }) => {
    // the page offers to move the search box's term into the listing so that what it finds can
    // be deleted; if the term did not reach the server, or did not count as narrowing there,
    // this listing would offer a delete button whose request is refused
    await setupCommonRoutes(page, { user: MOCK_ADMIN_USER });
    await setupPlanStatusRoute(page, MOCK_PLAN_LIST, MOCK_PLAN_INFO);
    await mockPlanRoute(page);

    /** @type {Array<string>} */
    const previewUrls = [];
    await page.route("**/api/plan/delete-preview*", (route) => {
      previewUrls.push(route.request().url());
      return route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({ listed: 12, deletable: 12, kept: 0, published: 0, target: 12 }),
      });
    });

    /** @type {Array<string>} */
    const deleteUrls = [];
    await page.route("**/api/plan?*", (route) => {
      if (route.request().method() !== "DELETE") return route.fallback();
      deleteUrls.push(route.request().url());
      return route.fulfill({
        status: 202,
        contentType: "application/json",
        body: JSON.stringify({ state: "DONE", plans: 12, tests: 0, logEntries: 0, target: 12 }),
      });
    });
    await page.route("**/api/plan/delete-status", (route) =>
      route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({ state: "DONE", plans: 12, tests: 0, logEntries: 0, target: 12 }),
      }),
    );

    await page.goto("/plans.html?search=ciba");

    // a search alone narrows the listing, so it is offered like any other filter
    await expect(page.locator("[data-testid='plan-filter-search']")).toHaveAttribute(
      "label",
      "Search: ciba",
    );
    await expect(page.locator(`${DELETE_BUTTON} button`)).toBeEnabled();

    await page.locator(DELETE_BUTTON).click();
    await expect
      .poll(() => previewUrls.some((url) => new URL(url).searchParams.get("search") === "ciba"))
      .toBe(true);
    await expect(page.locator("[data-testid='plan-bulk-delete-counts']")).toContainText(
      "12 plans match",
    );

    await page.locator(CONFIRM_BUTTON).click();
    await expect.poll(() => deleteUrls.length).toBe(1);
    const sent = new URL(deleteUrls[0]);
    expect(sent.searchParams.get("search")).toBe("ciba");
    expect(sent.searchParams.get("confirm")).toBe("12");
  });

  test("shows the reason when the server refuses", async ({ page }) => {
    await setupCommonRoutes(page, { user: MOCK_ADMIN_USER });
    await setupPlanStatusRoute(page, MOCK_PLAN_LIST, MOCK_PLAN_INFO);
    await mockPlanRoute(page);
    await mockPreview(page, { listed: 10, deletable: 10, kept: 0, published: 0, target: 10 });

    await page.route("**/api/plan?*", (route) => {
      if (route.request().method() !== "DELETE") return route.fallback();
      return route.fulfill({
        status: 409,
        contentType: "application/json",
        body: JSON.stringify({ error: "a bulk delete is already running" }),
      });
    });

    await page.goto(FILTERED_URL);
    await page.locator(DELETE_BUTTON).click();
    await page.locator(CONFIRM_BUTTON).click();

    await expect(page.locator("[data-testid='plan-bulk-delete-error']")).toContainText(
      "a bulk delete is already running",
    );
  });

  test("offers nothing to delete when everything matching is kept", async ({ page }) => {
    await setupCommonRoutes(page, { user: MOCK_ADMIN_USER });
    await setupPlanStatusRoute(page, MOCK_PLAN_LIST, MOCK_PLAN_INFO);
    await mockPlanRoute(page);
    await mockPreview(page, { listed: 32, deletable: 0, kept: 32, published: 0, target: 0 });

    await page.goto(FILTERED_URL);
    await page.locator(DELETE_BUTTON).click();

    await expect(page.locator("[data-testid='plan-bulk-delete-counts']")).toContainText(
      "32 are kept",
    );
    // cts-button forwards the host's `disabled` to the inner native button,
    // which is what :disabled (and so toBeDisabled) reads
    await expect(page.locator(`${CONFIRM_BUTTON} button`)).toBeDisabled();
  });

  test("published plans go only once asked for, and the count follows the choice", async ({
    page,
  }) => {
    await setupCommonRoutes(page, { user: MOCK_ADMIN_USER });
    await setupPlanStatusRoute(page, MOCK_PLAN_LIST, MOCK_PLAN_INFO);
    await mockPlanRoute(page);
    await page.route("**/api/plan/delete-preview*", (route) => {
      const included =
        new URL(route.request().url()).searchParams.get("includePublished") === "true";
      return route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify(
          included
            ? { listed: 42, deletable: 40, kept: 2, published: 40, target: 40 }
            : { listed: 42, deletable: 0, kept: 42, published: 40, target: 0 },
        ),
      });
    });
    /** @type {Array<string>} */
    const deleteUrls = [];
    await page.route("**/api/plan?*", (route) => {
      if (route.request().method() !== "DELETE") return route.fallback();
      deleteUrls.push(route.request().url());
      return route.fulfill({
        status: 409,
        contentType: "application/json",
        body: JSON.stringify({ error: "a bulk delete is already running" }),
      });
    });

    await page.goto(FILTERED_URL);
    await page.locator(DELETE_BUTTON).click();

    const counts = page.locator("[data-testid='plan-bulk-delete-counts']");
    const warning = page.locator("[data-testid='plan-bulk-delete-published-warning']");
    const include = page.getByLabel("Also delete 40 published plans");
    await expect(counts).toContainText(
      "42 are kept because they are immutable (2) or published (40)",
    );
    await expect(include).not.toBeChecked();
    await expect(warning).toHaveCount(0);
    await expect(page.locator(`${CONFIRM_BUTTON} button`)).toBeDisabled();

    await include.check();
    await expect(warning).toContainText("will stop working");
    await expect(counts).toContainText("40 will be deleted");
    await expect(counts).toContainText("2 are kept because they are immutable.");

    await page.locator(CONFIRM_BUTTON).click();
    await expect.poll(() => deleteUrls.length).toBe(1);
    const sent = new URL(deleteUrls[0]).searchParams;
    expect(sent.get("includePublished")).toBe("true");
    expect(sent.get("confirm")).toBe("40");

    // the choice is made for one delete: opening the dialog again starts without it
    await page.keyboard.press("Escape");
    await expect(include).toBeHidden();
    await page.locator(DELETE_BUTTON).click();
    await expect(include).toBeVisible();
    await expect(include).not.toBeChecked();
    await expect(counts).toContainText("0 will be deleted");
  });

  test("published plans are not offered when the listing is not one owner's", async ({ page }) => {
    await setupCommonRoutes(page, { user: MOCK_ADMIN_USER });
    await setupPlanStatusRoute(page, MOCK_PLAN_LIST, MOCK_PLAN_INFO);
    await mockPlanRoute(page);
    await mockPreview(page, { listed: 42, deletable: 2, kept: 40, published: 40, target: 2 });

    await page.goto("/plans.html?to=2025-08-17");
    await page.locator(DELETE_BUTTON).click();

    await expect(page.locator("[data-testid='plan-bulk-delete-counts']")).toContainText(
      "40 are kept because they are published.",
    );
    await expect(page.locator(INCLUDE_PUBLISHED)).toHaveCount(0);
  });

  test("is refused while a search is narrowing what is on screen", async ({ page }) => {
    await setupCommonRoutes(page, { user: MOCK_ADMIN_USER });
    await setupPlanStatusRoute(page, MOCK_PLAN_LIST, MOCK_PLAN_INFO);
    await mockPlanRoute(page);

    await page.goto(FILTERED_URL);
    await expect(page.locator(`${DELETE_BUTTON} button`)).toBeEnabled();

    // the search box narrows only what is rendered, so what would be deleted is
    // no longer what the admin can see
    await page.locator("input[type='search']").fill("ciba");

    await expect(page.locator(`${DELETE_BUTTON} button`)).toBeDisabled();
    await expect(page.locator(DELETE_BUTTON)).toHaveAttribute("title", /search box narrows only/);
    await expect(page.locator(SERVER_SEARCH)).toBeVisible();
  });

  test("offers to hand the search to the server, which puts the delete back in reach", async ({
    page,
  }) => {
    await setupCommonRoutes(page, { user: MOCK_ADMIN_USER });
    await setupPlanStatusRoute(page, MOCK_PLAN_LIST, MOCK_PLAN_INFO);

    /** @type {Array<string>} */
    const listingUrls = [];
    await page.route("**/api/plan?*", (route) => {
      if (route.request().method() !== "GET") return route.fallback();
      listingUrls.push(route.request().url());
      return route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify(MOCK_PLAN_LIST),
      });
    });
    await mockPreview(page, { listed: 3, deletable: 3, kept: 0, published: 0, target: 3 });

    await page.goto(FILTERED_URL);
    await page.locator("input[type='search']").fill("ciba");
    await page.locator(SERVER_SEARCH).click();

    // the term moved out of the box and into the listing itself
    await expect(page.locator("input[type='search']")).toHaveValue("");
    await expect(page.locator("[data-testid='plan-filter-search']")).toHaveAttribute(
      "label",
      "Search: ciba",
    );
    await expect(page).toHaveURL(/[?&]search=ciba/);

    // the listing was re-fetched from the server WITH the term
    await expect
      .poll(() => listingUrls.some((url) => new URL(url).searchParams.get("search") === "ciba"))
      .toBe(true);

    // and deleting is on the table again, carrying that same term
    await expect(page.locator(`${DELETE_BUTTON} button`)).toBeEnabled();
    await page.locator(DELETE_BUTTON).click();
    await expect(page.locator("[data-testid='plan-bulk-delete-counts']")).toContainText(
      "3 plans match",
    );
  });
});

test.describe("plans.html — narrowing the listing without editing the URL", () => {
  test.beforeEach(async ({ page }) => {
    await setupFailFast(page);
  });

  test.afterEach(async ({ page }) => {
    expectNoUnmockedCalls(page);
  });

  test("the owner pill narrows the listing to that account", async ({ page }) => {
    await setupCommonRoutes(page, { user: MOCK_ADMIN_USER });
    await setupPlanStatusRoute(page, MOCK_PLAN_LIST, MOCK_PLAN_INFO);
    await mockPlanRoute(page);

    await page.goto("/plans.html");

    const link = page.locator("[data-testid='plan-owner-link']").first();
    const account = MOCK_PLAN_LIST.find((plan) => plan.owner)?.owner;
    const owner = account?.sub;
    await expect(link).toHaveAttribute("href", new RegExp(`owner=${owner}`));
    // the issuer travels with the sub, or the listing it opens is "everyone with that sub"
    await expect(link).toHaveAttribute(
      "href",
      new RegExp(`owner_iss=${encodeURIComponent(account?.iss ?? "")}`),
    );

    await link.click();
    await expect(page).toHaveURL(new RegExp(`owner=${owner}`));
    await expect(page).toHaveURL(new RegExp("owner_iss="));
    await expect(page.locator("[data-testid='plan-filter-owner']")).toHaveAttribute(
      "label",
      `Owner: ${owner}`,
    );
  });

  test("a sub with no issuer opens the listing unfiltered rather than half filtered", async ({
    page,
  }) => {
    // the server answers a half pair with a 400; the page must not send one, and a
    // hand-edited link must still open the listing
    await setupCommonRoutes(page, { user: MOCK_ADMIN_USER });
    await setupPlanStatusRoute(page, MOCK_PLAN_LIST, MOCK_PLAN_INFO);
    await mockPlanRoute(page);

    await page.goto("/plans.html?owner=104383237143811096540");

    await expect(page.locator("[data-testid='plan-filter-owner']")).toHaveCount(0);
    await expect(page.locator(DELETE_BUTTON)).toHaveCount(0);
  });

  test("the Started control narrows the listing to an age", async ({ page }) => {
    await setupCommonRoutes(page, { user: MOCK_ADMIN_USER });
    await setupPlanStatusRoute(page, MOCK_PLAN_LIST, MOCK_PLAN_INFO);
    await mockPlanRoute(page);

    await page.goto("/plans.html");
    await page.locator("[data-testid='plan-age-filter']").selectOption("1y");

    const to = new Date();
    to.setFullYear(to.getFullYear() - 1);
    await expect(page).toHaveURL(new RegExp(`to=${to.toISOString().slice(0, 10)}`));
    await expect(page.locator("[data-testid='plan-filter-from']")).toBeVisible();
  });

  test("the Family and Plan controls narrow the listing, retired names included", async ({
    page,
  }) => {
    await setupCommonRoutes(page, { user: MOCK_ADMIN_USER });
    await setupPlanStatusRoute(page, MOCK_PLAN_LIST, MOCK_PLAN_INFO);
    await mockPlanRoute(page);

    await page.goto("/plans.html");

    // every family and plan name the suite has, not just those of the plans on
    // this page - including the ones it no longer publishes, which is most of
    // what an old listing is made of
    const plan = page.locator("[data-testid='plan-name-filter']");
    await expect(plan.locator("option")).toContainText([
      "Any plan",
      "fapi-ciba-id1-test-plan",
      "fapi-ciba-test-plan (retired)",
      "oidcc-basic-certification-test-plan",
    ]);

    await page.locator("[data-testid='plan-family-filter']").selectOption("FAPI-CIBA");
    await expect(page).toHaveURL(/family=FAPI-CIBA/);
    await expect(page.locator("[data-testid='plan-filter-family']")).toHaveAttribute(
      "label",
      "Family: FAPI-CIBA",
    );

    // and the plan control now offers only that family's names
    await expect(plan.locator("option")).toHaveCount(3);

    await plan.selectOption("fapi-ciba-test-plan");
    await expect(page).toHaveURL(/plan=fapi-ciba-test-plan/);
    await expect(page.locator("[data-testid='plan-filter-plan']")).toHaveAttribute(
      "label",
      "Plan: fapi-ciba-test-plan",
    );
  });

  test("the Family and Plan controls show what the listing is already narrowed to", async ({
    page,
  }) => {
    await setupCommonRoutes(page, { user: MOCK_ADMIN_USER });
    await setupPlanStatusRoute(page, MOCK_PLAN_LIST, MOCK_PLAN_INFO);
    await mockPlanRoute(page);

    await page.goto("/plans.html?family=FAPI-CIBA&plan=fapi-ciba-id1-test-plan");

    await expect(page.locator("[data-testid='plan-family-filter']")).toHaveValue("FAPI-CIBA");
    await expect(page.locator("[data-testid='plan-name-filter']")).toHaveValue(
      "fapi-ciba-id1-test-plan",
    );
  });

  test("Immutable narrows the listing, and shows what it is narrowed to", async ({ page }) => {
    await setupCommonRoutes(page, { user: MOCK_ADMIN_USER });
    await setupPlanStatusRoute(page, MOCK_PLAN_LIST, MOCK_PLAN_INFO);
    await mockPlanRoute(page);

    await page.goto("/plans.html");
    await page.locator("[data-testid='plan-immutable-filter']").selectOption("true");

    await expect(page).toHaveURL(/immutable=true/);
    await expect(page.locator("[data-testid='plan-filter-immutable']")).toHaveAttribute(
      "label",
      "Immutable: yes",
    );

    await page.goto("/plans.html?immutable=false");
    await expect(page.locator("[data-testid='plan-immutable-filter']")).toHaveValue("false");
  });

  test("a plan's variants are offered once that plan is chosen, and not before", async ({
    page,
  }) => {
    await setupCommonRoutes(page, { user: MOCK_ADMIN_USER });
    await setupPlanStatusRoute(page, MOCK_PLAN_LIST, MOCK_PLAN_INFO);
    await mockPlanRoute(page);

    await page.goto("/plans.html");
    // a variant parameter belongs to a plan, so there is nothing to offer yet
    await expect(page.locator("[data-testid='plan-variant-controls']")).toHaveCount(0);

    await page.locator("[data-testid='plan-name-filter']").selectOption("fapi-ciba-id1-test-plan");
    await expect(page.locator("[data-testid='plan-variant-controls']")).toBeVisible();
    await expect(page.locator("[data-testid='plan-variant-ciba_mode']")).toBeVisible();
    await expect(page.locator("[data-testid='plan-variant-client_auth_type']")).toBeVisible();
    // and only that plan's
    await expect(page.locator("[data-testid='plan-variant-server_metadata']")).toHaveCount(0);

    await page.locator("[data-testid='plan-variant-ciba_mode']").selectOption("poll");
    await expect(page).toHaveURL(/variant\.ciba_mode=poll/);
    await expect(page.locator("[data-testid='plan-filter-variant-ciba_mode']")).toHaveAttribute(
      "label",
      "ciba_mode: poll",
    );

    // moving to a plan that does not define it drops it rather than filtering on
    // something that plan can never match
    await page
      .locator("[data-testid='plan-name-filter']")
      .selectOption("oidcc-basic-certification-test-plan");
    await expect(page).not.toHaveURL(/ciba_mode/);
    await expect(page.locator("[data-testid='plan-variant-server_metadata']")).toBeVisible();
  });

  test("a retired plan offers no variants, the registry not knowing it", async ({ page }) => {
    await setupCommonRoutes(page, { user: MOCK_ADMIN_USER });
    await setupPlanStatusRoute(page, MOCK_PLAN_LIST, MOCK_PLAN_INFO);
    await mockPlanRoute(page);

    await page.goto("/plans.html?plan=fapi-ciba-test-plan");

    await expect(page.locator("[data-testid='plan-name-filter']")).toHaveValue(
      "fapi-ciba-test-plan",
    );
    await expect(page.locator("[data-testid='plan-variant-controls']")).toHaveCount(0);
  });

  test("the Started control shows the age the listing is already narrowed to", async ({ page }) => {
    // a <select> cannot be set through Lit's `.value`: the property is committed
    // before its <option> children exist, so without setting it after render the
    // control reads "Any time" while the listing is narrowed to a period
    await setupCommonRoutes(page, { user: MOCK_ADMIN_USER });
    await setupPlanStatusRoute(page, MOCK_PLAN_LIST, MOCK_PLAN_INFO);
    await mockPlanRoute(page);

    const twoYearsAgo = new Date();
    twoYearsAgo.setFullYear(twoYearsAgo.getFullYear() - 2);
    await page.goto(`/plans.html?to=${twoYearsAgo.toISOString().slice(0, 10)}`);

    await expect(page.locator("[data-testid='plan-age-filter']")).toHaveValue("2y");

    // and a bound that is none of the presets is shown as such, not as "Any time"
    await page.goto("/plans.html?to=2024-03-07");
    await expect(page.locator("[data-testid='plan-age-filter']")).toHaveValue("custom");
  });
});
