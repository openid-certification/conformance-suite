import { html } from "lit";
import { expect, within, waitFor, userEvent, spyOn } from "storybook/test";
import { delay, http, HttpResponse } from "msw";
import { MOCK_PLAN_LIST, MOCK_PLAN_INFO } from "@fixtures/mock-plans.js";
import "./cts-plan-list.js";
import { emptyFilter } from "./plan-list-filter.js";

export default {
  title: "Pages/cts-plan-list",
  component: "cts-plan-list",
  parameters: {
    // Page-level story: opt in to Chromatic snapshots. Component stories are
    // excluded by default in frontend/.storybook/preview.js.
    chromatic: { disableSnapshot: false },
  },
};

// --- Helpers ---

async function waitForPlansToLoad(canvasElement) {
  await waitFor(
    () => {
      const loading = canvasElement.querySelector("cts-loading-state");
      expect(loading).toBeNull();
    },
    { timeout: 3000 },
  );
}

/**
 * Resolve the inner `<button>` rendered inside a cts-button host with the
 * given selector. Required because cts-button renders to its own light DOM
 * and Lit binds `@click` on the inner `<button>` (a click on the host does
 * not fire the inner handler — see components/AGENTS.md §2).
 *
 * @param {Element | null | undefined} host
 * @returns {HTMLButtonElement}
 */
function innerButton(host) {
  if (!host) throw new Error("innerButton: host element is null");
  const btn = host.querySelector("button");
  if (!btn) throw new Error("innerButton: no <button> inside host");
  return /** @type {HTMLButtonElement} */ (btn);
}

// `/api/plan/:planId` also matches the listing's sibling endpoints; a resolver
// that returns nothing for those lets the handler registered for them answer.
const NOT_A_PLAN_ID = new Set([
  "filter-options",
  "delete-preview",
  "delete-status",
  "delete-cancel",
]);

// A per-plan status handler that never resolves, so module status boxes stay
// in their initial `pending` state for deterministic assertions. Used by the
// pending-box story; the resolution stories use `planStatusHandler`.
const neverResolvingStatus = http.get(
  "/api/plan/:planId",
  ({ params }) =>
    NOT_A_PLAN_ID.has(/** @type {string} */ (params.planId)) ? undefined : new Promise(() => {}), // intentionally never settles
);

/**
 * Read the status-segment color variant for a module from its
 * `<cts-plan-status mode="overview">` bar. The per-module segment is found by
 * its accessible name (`"<moduleId>: <status word>"`); the trailing colon
 * disambiguates prefixes (e.g. "oidcc-server" vs "oidcc-server-rotate-keys").
 * Returns the variant suffix (e.g. "pass") or null when no segment is present.
 * @param {ParentNode} root
 * @param {string} moduleId
 * @returns {string|null}
 */
function boxVariant(root, moduleId) {
  const segments = root.querySelectorAll('cts-plan-status [data-testid="plan-status-segment"]');
  const seg = Array.from(segments).find((s) =>
    (s.getAttribute("aria-label") || "").startsWith(`${moduleId}:`),
  );
  if (!seg) return null;
  const cls = [...seg.classList].find((c) => c.startsWith("cts-pst-seg--"));
  return cls ? cls.replace("cts-pst-seg--", "") : null;
}

/**
 * Build the `/api/plan/:planId` handler behind the per-card status fetch.
 * Answers the plan from `plans` with each module's latest `{ status, result }`
 * taken from `infoMap` (keyed by the module's last instance id), as the server
 * attaches them; an unknown plan id 404s (exercising the fail-soft → neutral
 * path). Pass a `requested` array to record which plan ids were fetched.
 *
 * @param {Array<{_id: string, modules?: Array<any>}>} [plans]
 * @param {Record<string, {status: string, result: string}>} [infoMap]
 * @param {string[]} [requested]
 */
function planStatusHandler(plans = MOCK_PLAN_LIST, infoMap = MOCK_PLAN_INFO, requested) {
  return http.get("/api/plan/:planId", ({ params }) => {
    const id = /** @type {string} */ (params.planId);
    if (NOT_A_PLAN_ID.has(id)) return undefined;
    if (requested) requested.push(id);
    const plan = plans.find((p) => p._id === id);
    if (!plan) return new HttpResponse(null, { status: 404 });
    const modules = (plan.modules || []).map((mod) => {
      const run = infoMap[(mod.instances || [])[mod.instances.length - 1]];
      return run ? { ...mod, ...run } : mod;
    });
    return HttpResponse.json({ ...plan, modules });
  });
}

/**
 * Every `/api/plan` query the FilteredByChips story caused, in order — the
 * only place a play function can prove that removing a chip really went back
 * to the SERVER rather than re-filtering what was already on screen. Reset by
 * that story's `beforeEach`.
 * @type {Array<string>}
 */
const PLAN_REQUESTS = [];

/**
 * The filter a drill-down from a weekly bar of the statistics page produces.
 * @returns {import("./plan-list-filter.js").PlanListFilter} That filter.
 */
function drillDownFilter() {
  return {
    ...emptyFilter(),
    family: "OID4VP",
    plan: "",
    variant: { client_auth_type: "private_key_jwt" },
    cert: "",
    from: "2026-05-04",
    to: "2026-05-11",
  };
}

/**
 * The chip badge with a given test id, and the `role="button"` span inside it
 * that is the actual click target (cts-badge renders to its own light DOM).
 * @param {ParentNode} root - The story canvas.
 * @param {string} key - Chip key, e.g. `family`.
 * @returns {HTMLElement} The clickable span.
 */
function chipButton(root, key) {
  const badge = /** @type {HTMLElement} */ (
    root.querySelector(`[data-testid="plan-filter-${key}"]`)
  );
  expect(badge).toBeTruthy();
  const span = /** @type {HTMLElement} */ (badge.querySelector('span[role="button"]'));
  expect(span).toBeTruthy();
  return span;
}

// --- Stories ---

export const Default = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", () => HttpResponse.json(MOCK_PLAN_LIST)),
        neverResolvingStatus,
      ],
    },
  },
  render: () => html`<cts-plan-list></cts-plan-list>`,
  async play({ canvasElement, step }) {
    const canvas = within(canvasElement);
    await waitForPlansToLoad(canvasElement);

    // Target plan-001 by id rather than DOM position — the default sort is
    // Started (newest), so the first card is not necessarily the first fixture
    // entry. Shared across phases below.
    const planCard = canvasElement.querySelector(
      '[data-testid="plan-list-item"][data-plan-id="plan-001"]',
    );

    await step("search + sort toolbar renders (mirrors cts-log-list)", async () => {
      expect(canvasElement.querySelector(".cts-plan-list-search input")).toBeTruthy();
      expect(canvasElement.querySelector(".cts-plan-list-sort select")).toBeTruthy();
    });

    await step("one card per plan", async () => {
      const cards = canvasElement.querySelectorAll('[data-testid="plan-list-item"]');
      expect(cards.length).toBe(MOCK_PLAN_LIST.length);
    });

    await step("plan names render", async () => {
      expect(canvas.getByText("oidcc-basic-certification-test-plan")).toBeInTheDocument();
      expect(canvas.getByText("fapi2-security-profile-final-test-plan")).toBeInTheDocument();
    });

    await step("plan-name anchor carries the real destination URL", async () => {
      // Real href (not "#") so cmd-click, middle-click, right-click "Open in new
      // tab", browser hover preview, and screen-reader destination announcement
      // all work.
      expect(planCard).toBeTruthy();
      const planLink = /** @type {HTMLAnchorElement | null} */ (
        planCard.querySelector("a.plan-name-link")
      );
      expect(planLink?.getAttribute("href")).toBe("plan-detail.html?plan=plan-001");
    });

    await step("plan id renders as the card slug", async () => {
      expect(planCard.querySelector(".cts-plan-card-slug")?.textContent).toBe("plan-001");
    });

    await step("each module renders one color-coded status segment", async () => {
      const totalModules = MOCK_PLAN_LIST.reduce((n, p) => n + (p.modules?.length || 0), 0);
      const segments = canvasElement.querySelectorAll(
        'cts-plan-status [data-testid="plan-status-segment"]',
      );
      expect(segments.length).toBe(totalModules);
    });

    await step("Started value renders through cts-time", async () => {
      // A native <time> whose title carries the full absolute date on hover.
      const startedTime = planCard.querySelector("cts-time time");
      expect(startedTime).toBeTruthy();
      expect(startedTime?.getAttribute("datetime")).toBeTruthy();
    });

    await step("non-admin users do not see the owner pill", async () => {
      expect(canvasElement.querySelector(".plan-owner")).toBeNull();
    });
  },
};

export const SearchAndSort = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", () => HttpResponse.json(MOCK_PLAN_LIST)),
        neverResolvingStatus,
      ],
    },
  },
  render: () => html`<cts-plan-list></cts-plan-list>`,
  async play({ canvasElement, step }) {
    const canvas = within(canvasElement);
    await waitForPlansToLoad(canvasElement);

    const searchInput = canvasElement.querySelector('input[placeholder="Search test plans..."]');

    await step("all plans render initially", async () => {
      const cards = canvasElement.querySelectorAll('[data-testid="plan-list-item"]');
      expect(cards.length).toBe(MOCK_PLAN_LIST.length);
    });

    await step("search narrows the rendered cards client-side", async () => {
      expect(searchInput).toBeTruthy();
      await userEvent.type(searchInput, "fapi2");
      await waitFor(() => {
        const cards = canvasElement.querySelectorAll('[data-testid="plan-list-item"]');
        expect(cards.length).toBe(1);
      });
      expect(canvas.getByText("fapi2-security-profile-final-test-plan")).toBeInTheDocument();
      expect(canvas.queryByText("oidcc-basic-certification-test-plan")).toBeNull();
    });

    await step("clearing then sorting by name (A–Z) orders the cards", async () => {
      await userEvent.clear(searchInput);
      const sortSelect = /** @type {HTMLSelectElement} */ (
        canvasElement.querySelector(".cts-plan-list-sort select")
      );
      await userEvent.selectOptions(sortSelect, "name-asc");
      await waitFor(() => {
        const names = Array.from(
          canvasElement.querySelectorAll('[data-testid="plan-list-item"] .cts-plan-card-name'),
        ).map((el) => el.textContent);
        const sorted = [...names].sort((a, b) => a.localeCompare(b));
        expect(names).toEqual(sorted);
      });
    });
  },
};

export const ClickPlanName = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", () => HttpResponse.json(MOCK_PLAN_LIST)),
        neverResolvingStatus,
      ],
    },
  },
  render: () => html`<cts-plan-list></cts-plan-list>`,
  async play({ canvasElement }) {
    const canvas = within(canvasElement);
    await waitForPlansToLoad(canvasElement);

    let receivedPlanId = null;
    canvasElement.addEventListener("cts-plan-navigate", (e) => {
      receivedPlanId = e.detail.planId;
    });

    const planLink = canvas.getByText("oidcc-basic-certification-test-plan");
    await userEvent.click(planLink);

    expect(receivedPlanId).toBe("plan-001");
  },
};

/**
 * Modifier-key clicks (cmd/ctrl/shift/alt) and non-primary mouse buttons must
 * NOT trigger the custom `cts-plan-navigate` event — the browser handles those
 * natively by following the anchor's real href (e.g., opening in a new tab).
 * The component's `_handlePlanLinkClick` early-returns for those cases so the
 * page consumer doesn't ALSO navigate the current tab.
 */
export const ModifierKeyClickDoesNotDispatch = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", () => HttpResponse.json(MOCK_PLAN_LIST)),
        neverResolvingStatus,
      ],
    },
  },
  render: () => html`<cts-plan-list></cts-plan-list>`,
  async play({ canvasElement }) {
    await waitForPlansToLoad(canvasElement);

    let receivedPlanId = null;
    canvasElement.addEventListener("cts-plan-navigate", (e) => {
      receivedPlanId = e.detail.planId;
    });

    const planLink = /** @type {HTMLAnchorElement} */ (
      canvasElement.querySelector("a.plan-name-link")
    );
    expect(planLink).toBeTruthy();

    // Suppress the browser's default link-follow during the test so the test
    // iframe does not navigate away. In production the modifier-key path
    // INTENTIONALLY does not preventDefault so the browser opens a new tab.
    const stopNativeNav = (/** @type {Event} */ e) => e.preventDefault();
    planLink.addEventListener("click", stopNativeNav);

    try {
      planLink.dispatchEvent(
        new MouseEvent("click", { ctrlKey: true, bubbles: true, cancelable: true }),
      );
      expect(receivedPlanId).toBeNull();
    } finally {
      planLink.removeEventListener("click", stopNativeNav);
    }
  },
};

export const ViewConfig = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", () => HttpResponse.json(MOCK_PLAN_LIST)),
        neverResolvingStatus,
      ],
    },
  },
  render: () => html`<cts-plan-list></cts-plan-list>`,
  async play({ canvasElement, step }) {
    await waitForPlansToLoad(canvasElement);

    // The config JSON renders inside a read-only <cts-json-view>; the handle
    // is shared across the assertion phases below.
    let editor;

    await step("clicking the Config button opens the modal", async () => {
      // Click plan-001's Config button (target the inner <button> rendered by
      // cts-button — clicking the host bypasses Lit's @click handler). Target
      // plan-001 by id: the default Started-newest sort means it is not the
      // first card in the DOM.
      const configBtnHost = canvasElement.querySelector('.showConfigBtn[data-plan-id="plan-001"]');
      expect(configBtnHost).toBeTruthy();
      await userEvent.click(innerButton(configBtnHost));

      editor = /** @type {any} */ (
        await waitFor(
          () => {
            const el = document.querySelector("cts-json-view.config-json");
            if (!el) throw new Error("cts-json-view.config-json not yet attached");
            return el;
          },
          { timeout: 10000 },
        )
      );
    });

    await step("config JSON renders in the read-only editor", async () => {
      // Read the editor's `.value` rather than textContent.
      await editor.whenReady();
      expect(editor.value).toContain("server.issuer");
      expect(editor.value).toContain("https://op.example.com");
    });

    await step("exactly one JSON view is rendered", async () => {
      // cts-modal relocates slotted children; assert the swap did not leave a
      // duplicate view behind.
      const views = editor.querySelectorAll(".oidf-json-view");
      expect(views.length).toBe(1);
    });

    await step("plan id shows in the modal toolbar", async () => {
      // Scope to the modal's <code> — the card slug also renders "plan-001", so
      // a global getByText would match two nodes.
      await waitFor(() => {
        const modalCode = document.querySelector(".cts-plan-list-config-toolbar code");
        expect(modalCode?.textContent).toBe("plan-001");
      });
    });

    await step("Copy config writes the formatted payload to the clipboard", async () => {
      // Spy on navigator.clipboard.writeText (headless Chromium denies real
      // clipboard writes). restoreMocks: true auto-restores after the test.
      const clipboardSpy = spyOn(navigator.clipboard, "writeText").mockResolvedValue();

      const copyBtnHost = canvasElement.querySelector(".copy-config-btn");
      expect(copyBtnHost).toBeTruthy();
      await userEvent.click(innerButton(copyBtnHost));

      const expectedPayload = JSON.stringify(MOCK_PLAN_LIST[0].config, null, 4);
      await waitFor(() => {
        expect(clipboardSpy).toHaveBeenCalledWith(expectedPayload);
      });
    });
  },
};

/**
 * Plans created without saved configuration come over the wire as
 * `config: {}` (DBTestPlanService persists an empty `org.bson.Document`).
 * Those cards must render no Config button — a button that opens an empty
 * modal is the bug MR 1998's E1 finding called out.
 */
export const ConfigButtonHiddenWhenConfigIsEmpty = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", () =>
          HttpResponse.json([
            {
              _id: "plan-empty",
              planName: "oidcc-implicit-certification-test-plan",
              description: "Plan created without saved configuration",
              variant: { response_type: "id_token" },
              started: new Date().toISOString(),
              owner: { sub: "12345", iss: "https://accounts.google.com" },
              modules: [{ testModule: "oidcc-server-implicit", instances: [] }],
              config: {},
              publish: null,
              immutable: false,
            },
          ]),
        ),
        neverResolvingStatus,
      ],
    },
  },
  render: () => html`<cts-plan-list></cts-plan-list>`,
  async play({ canvasElement }) {
    await waitForPlansToLoad(canvasElement);

    const cards = canvasElement.querySelectorAll('[data-testid="plan-list-item"]');
    expect(cards.length).toBe(1);
    const configBtns = canvasElement.querySelectorAll("cts-button.showConfigBtn");
    expect(configBtns.length).toBe(0);
  },
};

/**
 * Module status segments: a module that has run shows a pulsing `pending`
 * segment (the per-plan status fetch is mocked to never resolve here, pinning the
 * initial state); a never-run module (empty `instances`) shows a static `skip`
 * segment. Each segment is wrapped in a tooltip naming the module + status.
 */
export const ModuleStatusBoxes = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", () =>
          HttpResponse.json([
            {
              _id: "plan-boxes",
              planName: "oidcc-basic-certification-test-plan",
              description: "Box states",
              variant: {},
              started: new Date().toISOString(),
              owner: { sub: "12345", iss: "https://accounts.google.com" },
              modules: [
                { testModule: "module-has-run", instances: ["inst-aaa"] },
                { testModule: "module-never-run", instances: [] },
              ],
              config: {},
              publish: null,
              immutable: false,
            },
          ]),
        ),
        neverResolvingStatus,
      ],
    },
  },
  render: () => html`<cts-plan-list></cts-plan-list>`,
  async play({ canvasElement }) {
    await waitForPlansToLoad(canvasElement);

    // One segment per module, each wrapped in a tooltip naming the module.
    const segments = canvasElement.querySelectorAll(
      'cts-plan-status [data-testid="plan-status-segment"]',
    );
    expect(segments.length).toBe(2);
    expect(
      canvasElement.querySelector(
        'cts-tooltip[content^="module-has-run"] [data-testid="plan-status-segment"]',
      ),
    ).toBeTruthy();

    // Has-run module → pending (pulsing) segment; never-run → static neutral.
    expect(boxVariant(canvasElement, "module-has-run")).toBe("pending");
    expect(boxVariant(canvasElement, "module-never-run")).toBe("neutral");
  },
};

/**
 * Module status boxes resolve to their concrete color once the card's
 * `/api/plan/<id>` returns. Each module's last instance
 * maps to a distinct result in MOCK_PLAN_INFO (pass / warn / fail), so the
 * full mapping is exercised — not just the happy path. A never-run module
 * (empty instances) stays a static skip box and is never fetched.
 */
export const BoxesResolveToStatus = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", () => HttpResponse.json(MOCK_PLAN_LIST)),
        planStatusHandler(),
      ],
    },
  },
  render: () => html`<cts-plan-list></cts-plan-list>`,
  async play({ canvasElement }) {
    await waitForPlansToLoad(canvasElement);

    // inst-001 PASSED → pass box (wait for the async resolution).
    await waitFor(() => {
      expect(boxVariant(canvasElement, "oidcc-server")).toBe("pass");
    });
    // inst-002 WARNING → warn; inst-004 FAILED → fail — the full mapping.
    expect(boxVariant(canvasElement, "oidcc-server-rotate-keys")).toBe("warn");
    expect(boxVariant(canvasElement, "fapi2-security-profile-ensure-signed-request")).toBe("fail");
    // Never-run module (empty instances) stays a static neutral box.
    expect(boxVariant(canvasElement, "oidcc-codereuse")).toBe("neutral");
  },
};

/**
 * Status costs one request per visible card, whatever the number of modules:
 * the recording handler proves each plan was fetched exactly once. A plan
 * whose modules have all never run needs no status and is not fetched.
 */
const NEVER_RUN_PLAN = {
  ...MOCK_PLAN_LIST[0],
  _id: "plan-never-run",
  modules: [{ testModule: "module-never-run", instances: [] }],
};

/** @type {string[]} */
const statusRequests = [];

export const OneStatusRequestPerPlan = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", () => HttpResponse.json([...MOCK_PLAN_LIST, NEVER_RUN_PLAN])),
        planStatusHandler([...MOCK_PLAN_LIST, NEVER_RUN_PLAN], MOCK_PLAN_INFO, statusRequests),
      ],
    },
  },
  render: () => html`<cts-plan-list></cts-plan-list>`,
  async play({ canvasElement }) {
    statusRequests.length = 0;
    await waitForPlansToLoad(canvasElement);

    // The never-run modules render a static neutral box.
    await waitFor(() => {
      expect(boxVariant(canvasElement, "oidcc-codereuse")).toBe("neutral");
    });
    expect(boxVariant(canvasElement, "module-never-run")).toBe("neutral");

    // Wait for the cards to resolve, then assert one fetch per plan that has
    // a run module — and none for the plan that has never run.
    await waitFor(() => {
      expect(boxVariant(canvasElement, "oidcc-server")).toBe("pass");
    });
    expect([...statusRequests].sort()).toEqual(MOCK_PLAN_LIST.map((p) => p._id).sort());
  },
};

/**
 * A failed status fetch (the plan was deleted since it was listed) settles the box at
 * the neutral skip color rather than leaving it pulsing — and does not throw
 * or blank the card.
 */
export const InfoErrorSettlesToSkip = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", () => HttpResponse.json(MOCK_PLAN_LIST)),
        // No plans known → every /api/plan/<id> is a 404.
        planStatusHandler([]),
      ],
    },
  },
  render: () => html`<cts-plan-list></cts-plan-list>`,
  async play({ canvasElement }) {
    await waitForPlansToLoad(canvasElement);

    // A module that has run but whose plan fetch 404s settles at neutral.
    await waitFor(() => {
      expect(boxVariant(canvasElement, "oidcc-server")).toBe("neutral");
    });
    // The card is still intact (not blanked by the error).
    expect(canvasElement.querySelectorAll('[data-testid="plan-list-item"]').length).toBe(
      MOCK_PLAN_LIST.length,
    );
  },
};

/**
 * The status fetch is gated to visible cards: with more than PAGE_SIZE (25)
 * plans loaded, only the first page's plans are fetched on load. "Show more"
 * reveals page two and lazily fetches its plans.
 */
const THIRTY_PLANS = Array.from({ length: 30 }, (_, i) => {
  const id = `plan-${String(i).padStart(3, "0")}`;
  return {
    _id: id,
    planName: `${id}-name`,
    description: "",
    variant: {},
    // Descending started so DOM order matches index order.
    started: new Date(Date.now() - i * 1000).toISOString(),
    owner: { sub: "12345", iss: "https://accounts.google.com" },
    modules: [{ testModule: "m", instances: [`inst-${String(i).padStart(3, "0")}`] }],
    config: {},
    publish: null,
    immutable: false,
  };
});

/** @type {string[]} */
const offScreenRequests = [];

export const OffScreenPlansNotFetched = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", () => HttpResponse.json(THIRTY_PLANS)),
        // No run is known, so every module settles neutral; what matters here
        // is which plan ids were fetched.
        planStatusHandler(THIRTY_PLANS, {}, offScreenRequests),
      ],
    },
  },
  render: () => html`<cts-plan-list></cts-plan-list>`,
  async play({ canvasElement, step }) {
    offScreenRequests.length = 0;
    await waitForPlansToLoad(canvasElement);

    await step("only the first page's plans are fetched on load", async () => {
      // First page (25) plans fetched; page-two plans (plan-025..029) are NOT
      // fetched until revealed.
      await waitFor(() => {
        expect(offScreenRequests.length).toBe(25);
      });
      expect(offScreenRequests).not.toContain("plan-029");
    });

    await step("revealing page two lazily fetches its plans", async () => {
      const showMore = canvasElement.querySelector('[data-testid="plan-list-show-more"]');
      await userEvent.click(innerButton(showMore));
      await waitFor(() => {
        expect(offScreenRequests).toContain("plan-029");
      });
    });
  },
};

// The default empty state (My view, no search): a distinct heading plus a
// Schedule-test action that guides the user to start their first test (R18),
// and a secondary View-published-plans action so the empty personal list
// still offers something to browse.
export const EmptyList = {
  parameters: {
    msw: {
      handlers: [http.get("/api/plan", () => HttpResponse.json([]))],
    },
  },
  render: () => html`<cts-plan-list></cts-plan-list>`,
  async play({ canvasElement }) {
    const canvas = within(canvasElement);
    await waitForPlansToLoad(canvasElement);

    const empty = canvasElement.querySelector('[data-testid="plan-list-empty"]');
    expect(empty).toBeTruthy();
    expect(canvas.getByText("No test plans yet")).toBeInTheDocument();
    expect(canvasElement.querySelector('[data-testid="plan-list-item"]')).toBeNull();

    // The empty state offers a Schedule-test action.
    const action = /** @type {HTMLAnchorElement} */ (
      await waitFor(() => {
        const a = empty.querySelector('a[href="schedule-test.html"]');
        expect(a).toBeTruthy();
        return a;
      })
    );
    expect(action.textContent?.trim()).toContain("Create a new test");

    // ... and a secondary action pointing at the Published view, side by
    // side with the primary.
    const secondary = /** @type {HTMLAnchorElement} */ (
      await waitFor(() => {
        const a = empty.querySelector('a[href="plans.html?public=true"]');
        expect(a).toBeTruthy();
        return a;
      })
    );
    expect(secondary.textContent?.trim()).toContain("View published plans");
    expect(secondary.classList.contains("oidf-btn-secondary")).toBe(true);
  },
};

/**
 * Searching to zero results shows distinct copy from the nothing-loaded
 * empty state, so the user understands the list is filtered rather than
 * empty (mirrors cts-log-list's two-case empty state).
 */
export const EmptySearch = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", () => HttpResponse.json(MOCK_PLAN_LIST)),
        neverResolvingStatus,
      ],
    },
  },
  render: () => html`<cts-plan-list></cts-plan-list>`,
  async play({ canvasElement }) {
    const canvas = within(canvasElement);
    await waitForPlansToLoad(canvasElement);

    const searchInput = canvasElement.querySelector('input[placeholder="Search test plans..."]');
    await userEvent.type(searchInput, "zzz-no-such-plan-zzz");

    await waitFor(() => {
      expect(canvas.getByText("No plans match your search")).toBeInTheDocument();
    });
    expect(canvasElement.querySelector('[data-testid="plan-list-item"]')).toBeNull();
  },
};

export const LoadingState = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", async () => {
          await new Promise((resolve) => setTimeout(resolve, 60000));
          return HttpResponse.json(MOCK_PLAN_LIST);
        }),
      ],
    },
  },
  render: () => html`<cts-plan-list></cts-plan-list>`,
  async play({ canvasElement }) {
    const canvas = within(canvasElement);

    await waitFor(() => {
      const spinner = canvasElement.querySelector("cts-loading-state cts-spinner");
      expect(spinner).toBeTruthy();
    });
    expect(canvas.getByText("Loading test plans…")).toBeInTheDocument();
    expect(canvasElement.querySelector('[data-testid="plan-list-item"]')).toBeNull();
  },
};

export const ApiError = {
  parameters: {
    msw: {
      handlers: [http.get("/api/plan", () => new HttpResponse(null, { status: 500 }))],
    },
  },
  render: () => html`<cts-plan-list></cts-plan-list>`,
  async play({ canvasElement }) {
    const canvas = within(canvasElement);
    await waitForPlansToLoad(canvasElement);

    const alert = canvasElement.querySelector(".oidf-alert-danger");
    expect(alert).toBeTruthy();
    expect(canvas.getByText(/Failed to load test plans/)).toBeInTheDocument();
    expect(canvasElement.querySelector('[data-testid="plan-list-item"]')).toBeNull();
  },
};

/**
 * A filtered listing whose fetch fails keeps its chips. A filter is what can
 * CAUSE the failure — `/api/plan` answers 400 for a variant parameter name it
 * cannot parse — so an error with the filters hidden would leave the reader
 * unable to see what was asked for, let alone clear it.
 */
export const FilteredApiError = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", () =>
          HttpResponse.json({ error: "variant.$where is not a variant name" }, { status: 400 }),
        ),
      ],
    },
  },
  beforeEach() {
    history.replaceState(null, "", "/iframe.html");
  },
  render: () => html`<cts-plan-list .filters=${drillDownFilter()}></cts-plan-list>`,
  async play({ canvasElement, step }) {
    await waitForPlansToLoad(canvasElement);

    await step("the error is shown, and says which parameter the server refused", async () => {
      const alert = canvasElement.querySelector(".oidf-alert-danger");
      expect(alert).toBeTruthy();
      // `{"error": …}` is what TestPlanApi answers a bad filter with, and it
      // is the only thing that says WHICH chip to remove; the status code on
      // its own leaves the reader guessing.
      expect(alert.textContent).toContain("variant.$where is not a variant name");
      expect(canvasElement.querySelector('[data-testid="plan-list-item"]')).toBeNull();
    });

    await step("and the filters are still there to be read and removed", async () => {
      expect(canvasElement.querySelector('[data-testid="plan-filters"]')).toBeTruthy();
      expect(canvasElement.querySelectorAll('[data-testid="plan-filters"] cts-badge').length).toBe(
        3,
      );
      await userEvent.click(chipButton(canvasElement, "family"));
      await waitFor(() => {
        expect(
          canvasElement.querySelectorAll('[data-testid="plan-filters"] cts-badge').length,
        ).toBe(2);
      });
    });
  },
};

export const AdminView = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", () => HttpResponse.json(MOCK_PLAN_LIST)),
        neverResolvingStatus,
      ],
    },
  },
  render: () => html`<cts-plan-list is-admin></cts-plan-list>`,
  async play({ canvasElement }) {
    const canvas = within(canvasElement);
    await waitForPlansToLoad(canvasElement);

    // One owner pill per card for admins.
    const ownerPills = canvasElement.querySelectorAll(".plan-owner");
    expect(ownerPills.length).toBe(MOCK_PLAN_LIST.length);

    // The owner subject is exposed via the pill's accessible label.
    const firstSub = ownerPills[0].querySelector(".ownerSub");
    expect(firstSub?.getAttribute("aria-label")).toBe("Subject: 12345");

    // Cards still render normally.
    expect(canvas.getByText("oidcc-basic-certification-test-plan")).toBeInTheDocument();
  },
};

export const PublicView = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", ({ request }) => {
          const url = new URL(request.url);
          const isPublic = url.searchParams.get("public") === "true";
          const plans = isPublic ? MOCK_PLAN_LIST.filter((p) => p.publish) : MOCK_PLAN_LIST;
          return HttpResponse.json(plans);
        }),
        neverResolvingStatus,
      ],
    },
  },
  render: () => html`<cts-plan-list is-public></cts-plan-list>`,
  async play({ canvasElement, step }) {
    const canvas = within(canvasElement);
    await waitForPlansToLoad(canvasElement);

    await step("only published plans surface in the public view", async () => {
      const publishedCount = MOCK_PLAN_LIST.filter((p) => p.publish).length;
      const cards = canvasElement.querySelectorAll('[data-testid="plan-list-item"]');
      expect(cards.length).toBe(publishedCount);

      expect(canvas.getByText("fapi2-security-profile-final-test-plan")).toBeInTheDocument();
      expect(canvas.queryByText("oidcc-basic-certification-test-plan")).toBeNull();
    });

    await step("owner pill and config button stay hidden", async () => {
      expect(canvasElement.querySelector(".plan-owner")).toBeNull();
      expect(canvasElement.querySelector(".showConfigBtn")).toBeNull();
    });

    await step("the detail link threads public=true", async () => {
      // So anonymous click-through (and open-in-new-tab) resolves —
      // plan-detail.html is public ONLY with the param.
      const publishedCard = canvasElement.querySelector(
        '[data-testid="plan-list-item"][data-plan-id="plan-002"]',
      );
      const publishedLink = /** @type {HTMLAnchorElement | null} */ (
        publishedCard?.querySelector("a.plan-name-link")
      );
      expect(publishedLink?.getAttribute("href")).toBe(
        "plan-detail.html?plan=plan-002&public=true",
      );
    });
  },
};

/**
 * Past PAGE_SIZE (25) plans, the listing paginates client-side with a
 * "Show more" button that reveals the next page.
 */
export const ShowMorePagination = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", () =>
          HttpResponse.json(
            Array.from({ length: 30 }, (_, i) => ({
              _id: `plan-${String(i).padStart(3, "0")}`,
              planName: `plan-${String(i).padStart(3, "0")}-name`,
              description: "",
              variant: {},
              started: new Date(Date.now() - i * 1000).toISOString(),
              owner: { sub: "12345", iss: "https://accounts.google.com" },
              modules: [{ testModule: "m", instances: [] }],
              config: {},
              publish: null,
              immutable: false,
            })),
          ),
        ),
        neverResolvingStatus,
      ],
    },
  },
  render: () => html`<cts-plan-list></cts-plan-list>`,
  async play({ canvasElement, step }) {
    await waitForPlansToLoad(canvasElement);

    await step("first page caps at PAGE_SIZE (25)", async () => {
      const cards = canvasElement.querySelectorAll('[data-testid="plan-list-item"]');
      expect(cards.length).toBe(25);
    });

    await step("Show more reveals the next page", async () => {
      const showMore = canvasElement.querySelector('[data-testid="plan-list-show-more"]');
      expect(showMore).toBeTruthy();
      await userEvent.click(innerButton(showMore));

      await waitFor(() => {
        const cards = canvasElement.querySelectorAll('[data-testid="plan-list-item"]');
        expect(cards.length).toBe(30);
      });
    });
  },
};

/**
 * The backend caps `/api/plan?length=` at 1000
 * (`PaginationRequest.setLength`); when there is a next page beyond the cap,
 * `PaginationRequest.getSliceResponse` answers with a SYNTHETIC
 * `recordsTotal` one row past what it returned (start+length+1), which is
 * how a plain-array response (every other story here) is told apart from a
 * truncated one. The listing must not present those 1000 rows as complete.
 */
export const TruncatedListing = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", () =>
          HttpResponse.json({
            draw: 1,
            recordsTotal: 1001,
            recordsFiltered: 1001,
            data: Array.from({ length: 1000 }, (_, i) => ({
              _id: `plan-${String(i).padStart(4, "0")}`,
              planName: `plan-${String(i).padStart(4, "0")}-name`,
              description: "",
              variant: {},
              started: new Date(Date.now() - i * 1000).toISOString(),
              owner: { sub: "12345", iss: "https://accounts.google.com" },
              modules: [],
              config: {},
              publish: null,
              immutable: false,
            })),
          }),
        ),
      ],
    },
  },
  render: () => html`<cts-plan-list></cts-plan-list>`,
  async play({ canvasElement }) {
    const canvas = within(canvasElement);
    await waitForPlansToLoad(canvasElement);

    await waitFor(() => {
      const notice = canvasElement.querySelector('[data-testid="plan-list-truncated"]');
      expect(notice).toBeTruthy();
    });
    expect(
      canvas.getByText(
        "Showing the newest 1,000 matching plans — narrow the filters or the date range " +
          "(for example use a weekly view) to see all of them.",
      ),
    ).toBeInTheDocument();

    // The "Show more" footer count carries the same "there may be more"
    // caveat as the notice above the list.
    const showMore = canvasElement.querySelector('[data-testid="plan-list-show-more"]');
    expect(showMore).toBeTruthy();
    expect(innerButton(showMore).textContent).toContain("Show more (25 of 1,000+)");
  },
};

/**
 * U8 — the Published view, when empty, shows orienting placeholder copy AND
 * offers a Schedule-test action, so the persistent entry point to start a test
 * is present here too (R11/R18). The body copy uses the same "Published test
 * plans" vocabulary as the page-level Published descriptor (R21/R22, U12).
 * (The My-view empty state is covered by EmptyList, which renders the same
 * default empty.)
 */
export const EmptyPublishedView = {
  parameters: {
    msw: {
      handlers: [http.get("/api/plan", () => HttpResponse.json([]))],
    },
  },
  render: () => html`<cts-plan-list is-public></cts-plan-list>`,
  async play({ canvasElement }) {
    const canvas = within(canvasElement);
    await waitForPlansToLoad(canvasElement);

    const empty = canvasElement.querySelector('[data-testid="plan-list-empty"]');
    expect(empty).toBeTruthy();
    expect(canvas.getByText("No published plans yet")).toBeInTheDocument();
    // Finalized R18 body copy, sharing the "Published test plans" vocabulary
    // with the page-level Published descriptor (R21/R22, U12).
    expect(
      canvas.getByText("Published test plans will appear here once they are shared."),
    ).toBeInTheDocument();

    // The Published-empty state also offers the Schedule-test action.
    const createLink = /** @type {HTMLAnchorElement} */ (
      await waitFor(() => {
        const a = empty.querySelector('a[href="schedule-test.html"]');
        expect(a).toBeTruthy();
        return a;
      })
    );
    expect(createLink.textContent?.trim()).toContain("Create a new test");

    // No secondary View-published-plans action here — it would link to the
    // view the user is already on. The Schedule-test anchor (awaited above)
    // proves the CTA row has rendered, so asserting "exactly one anchor"
    // can't pass vacuously and also catches a secondary rendering with a
    // mangled href.
    expect(empty.querySelectorAll("a").length).toBe(1);
  },
};

/**
 * The drill-down landing state: `plans.html` has read the filters out of its
 * query string and handed them over as a property, so the FIRST request
 * already carries them — the listing never paints an unfiltered set it then
 * has to correct.
 *
 * Each filter is a removable chip. The chips are `clickable` badges (the
 * badge IS the click target and nothing wraps it), so each one carries
 * `role="button"`, keyboard activation and the stronger affordance ring.
 * Removing one refetches — the SERVER applies these filters, unlike the
 * search box above the list, which is client-side.
 */
export const FilteredByChips = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", ({ request }) => {
          const url = new URL(request.url);
          PLAN_REQUESTS.push(url.search);
          // Stand in for the server: this family has nothing in the window,
          // which is exactly the state a drill-down can land in.
          if (url.searchParams.get("family")) return HttpResponse.json([]);
          return HttpResponse.json(MOCK_PLAN_LIST.filter((plan) => plan.publish));
        }),
        neverResolvingStatus,
      ],
    },
  },
  beforeEach() {
    // The component mirrors chip removals into the page URL, so a story that
    // did not reset it would hydrate the next one.
    history.replaceState(null, "", "/iframe.html?public=true");
    PLAN_REQUESTS.length = 0;
  },
  render: () => html`<cts-plan-list is-public .filters=${drillDownFilter()}></cts-plan-list>`,
  async play({ canvasElement, step }) {
    const canvas = within(canvasElement);
    await waitForPlansToLoad(canvasElement);

    await step("the first request already carries every filter", async () => {
      expect(PLAN_REQUESTS.length).toBe(1);
      const params = new URLSearchParams(PLAN_REQUESTS[0]);
      expect(params.get("public")).toBe("true");
      expect(params.get("family")).toBe("OID4VP");
      expect(params.get("variant.client_auth_type")).toBe("private_key_jwt");
      expect(params.get("from")).toBe("2026-05-04");
      // Exclusive, so it is the NEXT period's start — the day after the last
      // day the chip names.
      expect(params.get("to")).toBe("2026-05-11");
      expect(params.get("length")).toBe("1000");
    });

    await step("one chip per filter, each announced as a remove action", async () => {
      const row = canvasElement.querySelector('[data-testid="plan-filters"]');
      expect(row).toBeTruthy();
      const chips = Array.from(row.querySelectorAll("cts-badge"));
      expect(chips.map((chip) => chip.getAttribute("label"))).toEqual([
        "Family: OID4VP",
        "client_auth_type: private_key_jwt",
        "Started 4 May 2026 – 10 May 2026",
      ]);
      // The badge is the click target and nothing wraps it, so it is
      // `clickable`: a real button role, reachable by keyboard, with a name
      // that says what activating it does.
      const family = chipButton(canvasElement, "family");
      expect(family.getAttribute("tabindex")).toBe("0");
      // WCAG 2.5.3: the accessible name contains the visible label verbatim.
      expect(family.getAttribute("aria-label")).toBe("Remove filter: Family: OID4VP");
      expect(family.classList.contains("is-clickable")).toBe(true);
      // Not a toggle: no aria-pressed on a one-shot command.
      expect(family.hasAttribute("aria-pressed")).toBe(false);
    });

    await step("a filter that matches nothing says so, and offers the way out", async () => {
      expect(canvas.getByText("No plans match these filters")).toBeInTheDocument();
      const empty = canvasElement.querySelector('[data-testid="plan-list-empty"]');
      const clear = /** @type {HTMLAnchorElement} */ (
        empty.querySelector('a[href="plans.html?public=true"]')
      );
      expect(clear.textContent?.trim()).toContain("Clear filters");
    });

    await step("removing a chip refetches without it and rewrites the URL", async () => {
      await userEvent.click(chipButton(canvasElement, "family"));
      await waitFor(() => {
        expect(PLAN_REQUESTS.length).toBe(2);
      });
      const params = new URLSearchParams(PLAN_REQUESTS[1]);
      expect(params.get("family")).toBeNull();
      expect(params.get("variant.client_auth_type")).toBe("private_key_jwt");
      expect(params.get("from")).toBe("2026-05-04");
      // The dataset the user is on survives the rewrite: dropping `public`
      // would switch the Published tab back to My behind their back.
      expect(location.search).toBe(
        "?public=true&variant.client_auth_type=private_key_jwt&from=2026-05-04&to=2026-05-11",
      );
      await waitFor(() => {
        expect(canvasElement.querySelectorAll('[data-testid="plan-list-item"]').length).toBe(
          MOCK_PLAN_LIST.filter((plan) => plan.publish).length,
        );
      });
      expect(canvasElement.querySelectorAll('[data-testid="plan-filters"] cts-badge').length).toBe(
        2,
      );
    });

    await step("Clear all drops the rest in one go", async () => {
      await userEvent.click(
        /** @type {HTMLElement} */ (
          canvasElement.querySelector('[data-testid="plan-filters-clear"]')
        ),
      );
      await waitFor(() => {
        expect(PLAN_REQUESTS.length).toBe(3);
      });
      const params = new URLSearchParams(PLAN_REQUESTS[2]);
      expect(params.get("from")).toBeNull();
      expect(params.get("variant.client_auth_type")).toBeNull();
      expect(params.get("public")).toBe("true");
      expect(location.search).toBe("?public=true");
      await waitFor(() => {
        expect(canvasElement.querySelector('[data-testid="plan-filters"]')).toBeNull();
      });
    });
  },
};

/**
 * The bulk-delete dialog for one owner whose plans are mostly published, with the choice to
 * delete those too taken: the count to confirm follows it, and the dialog warns about links.
 */
export const BulkDeleteIncludingPublished = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", () => HttpResponse.json(MOCK_PLAN_LIST)),
        http.get("/api/plan/delete-preview", ({ request }) =>
          HttpResponse.json(
            new URL(request.url).searchParams.get("includePublished") === "true"
              ? { listed: 42, deletable: 41, kept: 1, published: 40, target: 41 }
              : { listed: 42, deletable: 1, kept: 41, published: 40, target: 1 },
          ),
        ),
        neverResolvingStatus,
      ],
    },
  },
  render: () =>
    html`<cts-plan-list
      is-admin
      .filters=${{ ...emptyFilter(), owner: "12345", owner_iss: "https://accounts.google.com" }}
    ></cts-plan-list>`,
  async play({ canvasElement, step }) {
    await waitForPlansToLoad(canvasElement);
    /** @returns {string} What the dialog says will happen. */
    const counts = () =>
      (
        canvasElement.querySelector('[data-testid="plan-bulk-delete-counts"]')?.textContent ?? ""
      ).replace(/\s+/g, " ");
    /** @returns {HTMLInputElement} The published-plans checkbox. */
    const include = () =>
      /** @type {HTMLInputElement} */ (
        canvasElement.querySelector('[data-testid="plan-bulk-delete-include-published"]')
      );

    await step("published plans are kept until they are asked for", async () => {
      await userEvent.click(
        innerButton(canvasElement.querySelector('[data-testid="plan-bulk-delete"]')),
      );
      await waitFor(() => expect(counts()).toContain("1 will be deleted"));
      expect(include().checked).toBe(false);
    });

    await step("asking for them counts again and warns", async () => {
      await userEvent.click(include());
      await waitFor(() => expect(counts()).toContain("41 will be deleted"));
      expect(
        canvasElement.querySelector('[data-testid="plan-bulk-delete-published-warning"]'),
      ).toBeTruthy();
    });
  },
};

/**
 * Two filter changes in a row, answered out of order. The first request is
 * slow and the second overtakes it, so the listing must show the SECOND
 * answer — and go on showing it when the first finally lands. Without a
 * request sequence guard the stale rows win simply by arriving last.
 */
export const StaleResponsesAreIgnored = {
  parameters: {
    msw: {
      handlers: [
        http.get("/api/plan", async ({ request }) => {
          const url = new URL(request.url);
          PLAN_REQUESTS.push(url.search);
          if (url.searchParams.get("family")) {
            // The filtered listing is the slow one, so removing its chip
            // starts a second request that answers first.
            await delay(400);
            return HttpResponse.json(MOCK_PLAN_LIST.slice(0, 1));
          }
          return HttpResponse.json(MOCK_PLAN_LIST);
        }),
        neverResolvingStatus,
      ],
    },
  },
  beforeEach() {
    history.replaceState(null, "", "/iframe.html");
    PLAN_REQUESTS.length = 0;
  },
  render: () => html`<cts-plan-list .filters=${drillDownFilter()}></cts-plan-list>`,
  async play({ canvasElement, step }) {
    await step("the chip is removed while the filtered request is still out", async () => {
      // The filter row renders during loading precisely so this is possible.
      await waitFor(() => {
        expect(canvasElement.querySelector('[data-testid="plan-filter-family"]')).toBeTruthy();
        // msw intercepts asynchronously, so the chip is on screen a tick
        // before the request it was rendered alongside is recorded.
        expect(PLAN_REQUESTS.length).toBe(1);
      });
      await userEvent.click(chipButton(canvasElement, "family"));
      await waitFor(() => {
        expect(PLAN_REQUESTS.length).toBe(2);
      });
      expect(new URLSearchParams(PLAN_REQUESTS[1]).get("family")).toBeNull();
    });

    await step("the second answer is what the reader gets", async () => {
      await waitForPlansToLoad(canvasElement);
      expect(canvasElement.querySelectorAll('[data-testid="plan-list-item"]').length).toBe(
        MOCK_PLAN_LIST.length,
      );
    });

    await step("and the overtaken one does not replace it when it lands", async () => {
      await delay(600);
      expect(canvasElement.querySelectorAll('[data-testid="plan-list-item"]').length).toBe(
        MOCK_PLAN_LIST.length,
      );
      // Nor does it put the list back into the loading state it left.
      expect(canvasElement.querySelector("cts-loading-state")).toBeNull();
      expect(canvasElement.querySelectorAll('[data-testid="plan-filters"] cts-badge').length).toBe(
        2,
      );
    });
  },
};

export {};

// Narrowest phone (mobile1, 320×568). Two things once widened the page here:
// the Family/Plan filter selects sized to their longest option, and the card
// grid column grew to the widest unbreakable variant token. The fixture
// carries a plan name longer than the viewport and a three-token variant so
// the story fails if either regresses.
const LONG_PLAN_NAME = "fapi2-security-profile-final-test-plan-with-a-name-longer-than-a-phone";
const NARROW_PLAN_LIST = [
  {
    ...MOCK_PLAN_LIST[0],
    _id: "plan-narrow",
    planName: LONG_PLAN_NAME,
    variant: {
      client_auth_type: "client_secret_basic",
      client_registration: "dynamic_client",
      fapi_profile: "openbanking_brazil",
    },
  },
  ...MOCK_PLAN_LIST.slice(1),
];

export const MobileNarrowestFits = {
  parameters: {
    viewport: { defaultViewport: "mobile1" },
    msw: {
      handlers: [
        http.get("/api/plan", () => HttpResponse.json(NARROW_PLAN_LIST)),
        http.get("/api/plan/filter-options", () =>
          HttpResponse.json({
            families: ["OpenID Connect Core", "FAPI 2.0 Security Profile"],
            plans: [
              { name: "oidcc-basic-certification-test-plan", family: "OpenID Connect Core" },
              { name: LONG_PLAN_NAME, family: "FAPI 2.0 Security Profile", retired: false },
            ],
          }),
        ),
        neverResolvingStatus,
      ],
    },
  },
  globals: {
    viewport: { value: "mobile1", isRotated: false },
  },
  render: () => html`<cts-plan-list is-admin></cts-plan-list>`,
  async play({ canvasElement, step }) {
    await waitForPlansToLoad(canvasElement);
    const rect = (el) => el.getBoundingClientRect();
    const root = document.documentElement;

    await step("the filter selects never widen the page", async () => {
      const planSelect = /** @type {HTMLSelectElement} */ (
        await waitFor(() => {
          const el = canvasElement.querySelector('[data-testid="plan-name-filter"]');
          expect(el).not.toBeNull();
          return el;
        })
      );
      expect(planSelect.options.length).toBeGreaterThan(1);
      const toolbar = /** @type {HTMLElement} */ (planSelect.closest(".cts-plan-list-toolbar"));
      for (const select of Array.from(toolbar.querySelectorAll("select"))) {
        expect(rect(select).right).toBeLessThanOrEqual(rect(toolbar).right + 0.5);
        expect(rect(select).left).toBeGreaterThanOrEqual(rect(toolbar).left - 0.5);
      }
      expect(root.scrollWidth).toBeLessThanOrEqual(root.clientWidth);
    });

    await step("every card keeps its children inside its border", async () => {
      const cards = Array.from(canvasElement.querySelectorAll('[data-testid="plan-list-item"]'));
      expect(cards.length).toBe(NARROW_PLAN_LIST.length);
      for (const card of cards) {
        const box = rect(card);
        expect(box.right).toBeLessThanOrEqual(root.clientWidth);
        const children = card.querySelectorAll(
          ".cts-plan-card-header, .cts-plan-card-meta-item, .cts-plan-card-actions, .plan-owner, cts-plan-status",
        );
        expect(children.length).toBeGreaterThan(0);
        for (const child of Array.from(children)) {
          expect(rect(child).right).toBeLessThanOrEqual(box.right + 0.5);
          expect(rect(child).left).toBeGreaterThanOrEqual(box.left - 0.5);
        }
      }
    });

    await step("the long variant wraps under its label instead of clipping", async () => {
      const card = /** @type {HTMLElement} */ (
        canvasElement.querySelector('[data-plan-id="plan-narrow"]')
      );
      const value = /** @type {HTMLElement} */ (
        card.querySelector(".cts-plan-card-meta-value.is-mono")
      );
      expect(value.textContent).toContain("client_registration=dynamic_client");
      expect(rect(value).right).toBeLessThanOrEqual(rect(card).right + 0.5);
      // Three tokens cannot fit on one 12px-mono line in a 280px card.
      expect(rect(value).height).toBeGreaterThan(20);
    });
  },
};
