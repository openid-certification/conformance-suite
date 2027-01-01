/**
 * Playwright page.route() helpers for E2E tests.
 *
 * All routes MUST be registered before page.goto() because page scripts fire
 * fetches at load time — e.g. <cts-navbar> requests /api/currentuser, and
 * lib/spec-links.js requests api/ui/spec_links?public=true on log views —
 * before the test can interact with the page.
 *
 * Playwright matches routes in REVERSE registration order (last registered = first tried).
 * Register setupFailFast() FIRST, then specific routes, so the catch-all runs last.
 */

import { MOCK_USER } from "../fixtures/mock-users.js";
import { MOCK_SERVER_INFO } from "../fixtures/mock-server.js";
import { MOCK_TEST_STATUS } from "../fixtures/mock-test-data.js";
import { MOCK_LOG_LIST } from "../fixtures/mock-log-list.js";
import {
  MOCK_PLANS,
  MOCK_PLAN_NO_VARIANTS,
  MOCK_GUIDED_PLANS,
  MOCK_PLAN_FILTER_OPTIONS,
} from "../fixtures/mock-plans.js";

/**
 * Register the three routes every page needs:
 * - /api/currentuser
 * - /api/server
 * - api/ui/spec_links and api/ui/spec_section_links (note: no leading slash —
 *   lib/spec-links.js uses relative URLs)
 *
 * Also stubs Google Fonts so the JetBrains Mono <link> on
 * log-detail/schedule-test/tokens/upload never stalls page.goto() on a real
 * CDN fetch — the resulting load-event delay was the source of intermittent
 * modal/visibility flakes after the OIDF design tokens landed.
 *
 * @param {import('@playwright/test').Page} page
 * @param {object} [options]
 * @param {object|null} [options.user] - User data, or null for 401
 */
export async function setupCommonRoutes(page, options = {}) {
  const user = options.user !== undefined ? options.user : MOCK_USER;

  await page.route("**fonts.googleapis.com/**", (route) =>
    route.fulfill({ status: 200, contentType: "text/css", body: "" }),
  );
  await page.route("**fonts.gstatic.com/**", (route) =>
    route.fulfill({ status: 200, contentType: "font/woff2", body: "" }),
  );

  await page.route("**/api/currentuser", (route) => {
    if (user === null) {
      return route.fulfill({ status: 401, body: "" });
    }
    return route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify(user),
    });
  });

  // Every page hosting <cts-plan-list> asks for the families and plan names its
  // filter controls offer. It is page furniture like /api/currentuser, so it is
  // mocked for every spec rather than in each one; a spec that cares about the
  // values overrides this route after calling setupCommonRoutes.
  await page.route("**/api/plan/filter-options*", (route) =>
    route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify(MOCK_PLAN_FILTER_OPTIONS),
    }),
  );

  // plan-detail.html asks for the plan-wide findings summary on every
  // non-public load. Empty by default, which renders nothing; a spec about the
  // summary overrides this route after calling setupCommonRoutes.
  await page.route("**/api/plan/*/findings", (route) =>
    route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({ findings: [] }),
    }),
  );

  // An IMAGE finding shows a thumbnail of each uploaded image.
  await page.route("**/api/plan/*/findings/*/image", (route) =>
    route.fulfill({
      status: 200,
      contentType: "image/svg+xml",
      body: '<svg xmlns="http://www.w3.org/2000/svg" width="4" height="4"/>',
    }),
  );

  // tokens.html asks how much of the run limits the user has used. No limits by
  // default, which renders nothing; a spec about the notice overrides this route
  // after calling setupCommonRoutes.
  await page.route("**/api/runner/budget", (route) =>
    route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({
        windows: [],
        retryAfterSeconds: null,
        imageTag: "release-v5.3.7",
        selfHostingUrl: "",
      }),
    }),
  );

  await page.route("**/api/server", (route) =>
    route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify(MOCK_SERVER_INFO),
    }),
  );

  await page.route("**/api/ui/spec_links*", (route) =>
    route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({
        "OIDCC-": "https://openid.net/specs/openid-connect-core-1_0.html#section-",
      }),
    }),
  );

  await page.route("**/api/ui/spec_section_links*", (route) =>
    route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({}),
    }),
  );

  // The favorites picker (schedule-test.html) seeds its list from
  // /api/favorite-plans. Default to an empty authenticated set so the stars
  // render normally; an anonymous user (user === null) gets 401, which the page
  // treats as "can't favorite" (disabled stars). Toggle-specific tests register
  // a stateful override after this (later registration wins). The trailing `**`
  // also covers the DELETE /api/favorite-plans/{plan} sub-path.
  await page.route("**/api/favorite-plans**", (route) => {
    if (user === null) {
      return route.fulfill({ status: 401, body: "" });
    }
    return route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({ plans: [] }),
    });
  });
}

/**
 * Register the routes schedule-test.html's init chain always hits,
 * regardless of mode: fail-fast first (per the registration-order
 * convention above), then the plans catalog, the lastconfig probe, and the
 * common trio. Shared by schedule-test-guided.spec.js and
 * schedule-test-monaco.spec.js.
 *
 * @param {import('@playwright/test').Page} page
 * @param {object} [options]
 * @param {Array<object>} [options.plans] - /api/plan/available payload
 *   (defaults to the full mock catalog including the guided-tree plans).
 * @param {object|null} [options.user] - Forwarded to setupCommonRoutes
 *   (null → 401 anonymous).
 */
export async function setupScheduleTestRoutes(page, options = {}) {
  await setupFailFast(page);
  await page.route("**/api/plan/available", (route) =>
    route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify(
        options.plans || [...MOCK_PLANS, MOCK_PLAN_NO_VARIANTS, ...MOCK_GUIDED_PLANS],
      ),
    }),
  );
  await page.route("**/api/lastconfig", (route) =>
    route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify({}) }),
  );
  await setupCommonRoutes(page, options.user !== undefined ? { user: options.user } : {});
}

/**
 * Register a wildcard /api/info/:testId route that returns MOCK_TEST_STATUS
 * with the testId from the URL. To provide test-specific data, pass entries
 * in testStatusMap — do NOT register separate /api/info/:id routes before
 * calling this function, because this wildcard would be registered after them
 * and Playwright checks last-registered routes first, causing it to shadow
 * more specific routes.
 */
export async function setupTestInfoRoute(page, testStatusMap = {}) {
  await page.route("**/api/info/**", (route) => {
    const url = new URL(route.request().url());
    const testId = url.pathname.split("/api/info/")[1];
    const data = testStatusMap[testId] || { ...MOCK_TEST_STATUS, _id: testId, testId };
    return route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify(data),
    });
  });
}

/**
 * Register a `GET /api/plan/:planId` route for the per-card status fetch of
 * the plans list: answers the plan from `plans` with each module's latest
 * `status` / `result` taken from `runs` (keyed by the module's last instance
 * id), as the server attaches them. A plan id not in `plans` is a 404, which
 * settles that card's segments at neutral. Requests that are not a GET of a
 * single plan (the listing itself, `filter-options`, `delete-preview`, a
 * DELETE, …) fall through to the routes registered for them.
 * @param {import('@playwright/test').Page} page
 * @param {Array<{_id: string, modules?: Array<object>}>} plans
 * @param {Object.<string, {status?: string, result?: string}>} runs
 */
export async function setupPlanStatusRoute(page, plans, runs = {}) {
  const reserved = new Set([
    "filter-options",
    "delete-preview",
    "delete-status",
    "delete-cancel",
    "available",
  ]);
  await page.route(/\/api\/plan\/[^/?]+(\?.*)?$/, (route) => {
    const id = decodeURIComponent(new URL(route.request().url()).pathname.split("/api/plan/")[1]);
    if (route.request().method() !== "GET" || reserved.has(id)) return route.fallback();
    const plan = plans.find((p) => p._id === id);
    if (!plan) return route.fulfill({ status: 404, contentType: "application/json", body: "{}" });
    const modules = (plan.modules || []).map((mod) => {
      const instances = /** @type {{instances?: string[]}} */ (mod).instances || [];
      const run = runs[instances[instances.length - 1]];
      return run ? { ...mod, status: run.status, result: run.result } : mod;
    });
    return route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({ ...plan, modules }),
    });
  });
}

/**
 * Wrap a plain data array in the DataTables server-side response envelope.
 * Reads draw/start/length from the request URL query params.
 */
export function wrapDataTablesResponse(data, requestUrl) {
  const url = new URL(requestUrl);
  const draw = parseInt(url.searchParams.get("draw") || "1", 10);
  const start = parseInt(url.searchParams.get("start") || "0", 10);
  const length = parseInt(url.searchParams.get("length") || "10", 10);
  const page = data.slice(start, start + length);

  return {
    draw,
    recordsTotal: data.length,
    recordsFiltered: data.length,
    data: page,
  };
}

/**
 * Register a fail-fast catch-all for any unmocked /api/* route.
 * MUST be called FIRST — Playwright matches routes in reverse registration
 * order, so the first-registered route runs last (as a true fallback).
 *
 * The handler aborts the request AND records the URL. After the test,
 * call {@link expectNoUnmockedCalls} to fail the test if any unmocked
 * API calls were made — route.abort() alone doesn't reliably fail tests
 * because pages may catch fetch errors and render an error modal.
 */
export async function setupFailFast(page) {
  /** @type {string[]} */
  page.__unmockedApiCalls = [];

  await page.route("**/api/**", (route) => {
    const url = route.request().url();
    page.__unmockedApiCalls.push(url);
    console.error(`[fail-fast] Unmocked API route: ${url}`);
    return route.abort("failed");
  });
}

/**
 * Assert that no unmocked API calls were recorded by setupFailFast.
 * Call this at the end of each test (or in afterEach) to surface
 * unmocked calls as real test failures.
 *
 * @param {import('@playwright/test').Page} page
 */
export function expectNoUnmockedCalls(page) {
  if (!page.__unmockedApiCalls) {
    throw new Error(
      "setupFailFast() was not called for this test — unmocked API calls would not be detected",
    );
  }
  const calls = page.__unmockedApiCalls;
  if (calls.length > 0) {
    throw new Error(`Unmocked API calls detected:\n  ${calls.join("\n  ")}`);
  }
}

/**
 * Register an /api/log route that records every request URL, plus the per-id
 * /api/plan/<id> name-resolution stub cts-log-list fires. Returns the recorded
 * URL array so a test can assert WHICH dataset (My vs Published) was fetched
 * across My/Published tab switches. Shared by logs.spec.js and
 * logs-url-compat.spec.js (the route-helper convention — AGENTS.md).
 *
 * @param {import('@playwright/test').Page} page
 * @param {ReadonlyArray<{planId?: string, testId?: string, status?: string, result?: string}>} [rows] - log rows to serve (defaults to MOCK_LOG_LIST)
 * @returns {Promise<string[]>} requested /api/log URLs, in order
 */
export async function recordLogRoute(page, rows = MOCK_LOG_LIST) {
  /** @type {string[]} */
  const logRequests = [];
  await page.route("**/api/log?*", (route) => {
    logRequests.push(route.request().url());
    return route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({
        draw: 1,
        recordsTotal: rows.length,
        recordsFiltered: rows.length,
        data: rows,
      }),
    });
  });
  await page.route("**/api/plan/*", (route) => {
    const planId = new URL(route.request().url()).pathname.replace("/api/plan/", "");
    return route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({ _id: planId, planName: `mock-plan-name-${planId}` }),
    });
  });
  return logRequests;
}
