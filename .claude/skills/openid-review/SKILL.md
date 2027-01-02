---
name: openid-review
description: Review code changes for correctness, spec compliance, and conformance suite conventions
---

# OpenID Conformance Suite Code Review

Review the current branch's changes from the point the branch diverged from a target branch. If an argument is provided, use it as the target branch; otherwise default to origin/master.

Concentrate on findings related to changes made on the branch — flag pre-existing issues in unchanged code in a separate section.

## Process

1. Identify all changed files using `git diff --name-only <target>...HEAD` (triple-dot) against the target branch — this shows only changes introduced on the current branch since it diverged, not unrelated changes on the target
2. Get the actual diff with `git diff <target>...HEAD` (triple-dot) to review only the branch's own changes
3. For each changed file, read the diff and enough surrounding context (callers, base classes) to understand the impact
4. **Find and read the relevant specifications:**
   - Read `src/main/java/net/openid/conformance/export/LogEntryHelper.java` to find the spec URL mappings (the `specLinks` HashMap maps prefixes like `"AUTHZEN-"` to spec base URLs)
   - Grep the changed files for spec reference strings (e.g., `"AUTHZEN-7.1"`, `"FAPI2SP-5.2.2"`) to identify which specs and sections are referenced
   - Look each prefix up in `library/specs/manifest.json`. A prefix under `documents` has its text checked in: read the version with `"role": "linked"` (the file path is relative to `library/specs/`; find a section with `grep -n '^8\.3\.  ' <file>`). That text is what the `LogEntryHelper` URL publishes, so don't fetch it again
   - A prefix under `excluded` has no public text in the repository. For `{"private": "<dir>"}` (ISO) read it from `../conformance-suite-private/library/iso/`; otherwise use WebFetch on the `LogEntryHelper` URL. Before fetching, test the exclusion reason against that URL: a reason such as "working copy at a mutable URL" or "no published source" is wrong if the URL is a numbered draft or final document on openid.net, rfc-editor.org or ietf.org with a `.txt`/`.xml`/`.zip` sibling. Report a reason that no longer holds as an important finding (the document belongs under `documents`; see "Adding a specification" in `library/README.md`), even though the branch did not touch the manifest. Third-party redistribution exclusions are expected; don't question those
   - Read the specific sections referenced by the code and extract the normative requirements (MUST/SHOULD/MAY), field definitions, and request/response formats
   - Verify that the linked document actually contains the referenced sections — if `LogEntryHelper` points to an older draft that lacks them, flag it as a critical finding (broken spec links in the test log)
5. Check each concern below, **verifying spec references against the actual spec text** — confirm section numbers match the right requirements, field required/optional status matches what the code enforces, and response formats match what the code expects
6. Present findings grouped by severity: critical, important, minor

## Review Concerns

### Correctness
- Dead code or unreachable paths
- Null/missing environment keys that would cause runtime failures
- `@PreEnvironment` and `@PostEnvironment` annotations matching actual usage
- Condition result severity must map to spec requirement language **for the behaviour under test**:
  - `ConditionResult.FAILURE` for mandatory clauses ("shall", "must")
  - `ConditionResult.WARNING` for recommended clauses ("should")
  - `ConditionResult.INFO` for optional behavior ("may") that the test is checking. A "may" describing a server choice that prevents the behaviour under test from being exercised is neither INFO nor a skip: it is a stop-on-failure FAILURE (see Skips below)
- Every code path in a condition must either call `error()` (to fail) or `logSuccess()`/`log()` (to pass) before returning
- New or modified condition calls must include a `requirements` string array referencing the relevant specification section, e.g., `callAndStopOnFailure(Cond.class, "RFC6749-4.1.3")`

### Conformance Suite Conventions
- Use `callAndStopOnFailure` vs `callAndContinueOnFailure` appropriately: `StopOnFailure` when the problem would prevent later test steps executing correctly; `ContinueOnFailure` when downstream steps are unaffected
- **Skips**: `fireTestSkipped` is only acceptable when the tester or the server declared out of play a feature that is optional under every profile that can reach the skip (PAR not advertised, optional `state` omitted, RSA not configured). Profiles that mandate the feature must stop with a FAILURE before the skip is reached: `FAPI2SPFinalRefreshToken` fails for Brazil via `FAPIBrazilRefreshTokenRequired` and only then skips for plain FAPI, where refresh tokens are optional. Flag as critical any skip introduced because a server's spec-permitted choice (substituted DCR metadata, a different auth method) means mandatory behaviour goes untested — that must be a FAILURE, otherwise the implementer can certify untested. Also flag profile-specific validators that accept base-spec options the profile forbids
- Environment paths navigated correctly (e.g., `env.getString("object", "nested.path")`)
- Error messages for configuration issues should reference UI labels from `schedule-test.html`, not internal JSON key names, and include "in the test configuration"
- Unit test files must follow the `*_UnitTest.java` naming convention
- New conditions require unit tests with thorough coverage, including edge cases
- Module-lifecycle unit tests that mock `TestExecutionManager` or poke private state via reflection are a finding; expect a CI pairing in `.gitlab-ci/run-tests.sh` instead
- WARNING severity requires a separate condition that calls `error()`, invoked by the caller with `ConditionResult.WARNING` — a condition's own `log()` is INFO-level, not a warning
- `@PublishTestModule` summary field must clearly communicate: what the test does, why, and the expected outcome
- New test modules must be added to relevant test plans and have associated configurations for automated regression testing
- **Configuration fields must be declared where they're consumed.** Fields the user fills in on `schedule-test.html` are only shown if they appear in the aggregated `configurationFields` for the plan/modules. When code added on the branch reads a new `client.*` (or other) config path, verify the path is declared via either `@ConfigurationFields({...})` on the abstract base class (for fields used by every concrete module in the family — preferred when the consuming Extract/Add condition is wired in the abstract base's sequence), `@PublishTestModule(configurationFields = ...)` on a specific module (for module-specific fields), or `@VariantConfigurationFields` (for fields only applicable under certain variants). A field that the code reads but no annotation declares is a UI bug — the user can't supply it through the form.
- American English throughout (e.g., "authorization" not "authorisation")
- **TLS certificate failures**: if new code handles TLS errors, verify it does not hard-fail on certificate rejections — the test should accept refusals at the SSL/TLS layer or HTML error responses where JSON is expected (warn, not fail)
- **Emulator vs validator**: a check weakened or removed so the suite's own emulator passes a CI pairing is a finding; the fix is an emulator change or an expected-failures entry. Conversely, don't ask for spec-conformance work on the emulated side unless a pairing needs it
- **Counterpart role**: two certified implementations must work with each other, so a change to what one role's tests accept, reject or exercise changes what the counterpart role's tests must enforce (see "Counterpart role" in AGENTS.md). Check this actively for every behaviour change in the diff, including changes to an emulator made only to keep a pairing passing:
  1. State what the change now lets the implementation under test do, or requires of it (e.g. "an OP may reject a request object signed with an algorithm it did not list").
  2. Derive what that demands of the counterpart (e.g. "an RP must only sign request objects with a listed algorithm") and read the clause that binds the counterpart.
  3. Open the counterpart's test package (`vci10issuer` ↔ `vci10wallet`, `vp1finalverifier` ↔ `vp1finalwallet`, server ↔ client modules and `condition/as` ↔ `condition/client`) and find the code that receives or produces the same element: grep for the field or header name, don't assume.
  4. If the counterpart's tests accept what a real counterpart must not send, or never exercise what it must now cope with, that is an important finding unless the branch adds the check or the MR links an issue for it. A green suite-vs-suite pairing is not evidence: the suite's own emulator only sends what the other side advertises.

  Report the result of this check in the review even when it finds nothing, naming the counterpart files you read

### Frontend Changes
- Frontend changes must follow `frontend/README.md`: `npm run test:ci` for JS/component changes, targeted Playwright E2E for changed static pages under `src/main/resources/static/`, and `test-storybook` when components, stories, play functions, or a11y-relevant behavior change.
- For UI-visible changes, verify the affected surface in a browser before reporting no findings: run the relevant Playwright spec for changed static pages (`cd frontend && npx playwright test e2e/<page>.spec.js`), run `npm run test-storybook` for changed `cts-*` components/stories, or open Storybook/the page manually when no automated spec covers the path. Flag missing coverage or observed regressions in keyboard/focus behavior, responsive layout, accessibility names/roles, loading/error/empty states, and text overflow/overlap.
- New or changed frontend API consumption must update the matching mocked fixtures in `frontend/e2e/fixtures/` and route helpers/specs; unmocked API calls or fixture shapes that do not match the backend are findings.
- Prefer existing `cts-*` components, OIDF tokens, and established page patterns. Flag hard-coded colors/spacing, ad hoc controls, raw Bootstrap-era markup, or new UI primitives where an existing component fits.
- `schedule-test.html` and guided-wizard changes require dedicated browser coverage for the affected user path, including resolved variants/config fields and any hide/show behavior.

### HTTP Endpoint Validation
- Use a **single condition** to make the HTTP call; perform **all validation** (status codes, headers, body) in **separate subsequent conditions** — this keeps each check isolated so the caller controls severity
- When calling an external endpoint: validate HTTP status code, `Content-Type`, `Cache-Control` (where spec requires it), required response body fields, and flag unknown fields as WARNING via a separate condition
- When receiving a request at an emulated endpoint: validate HTTP method, query parameters (empty if spec defines none), request body (empty if spec defines none), and relevant request headers (`Content-Type`, `Accept`)

### Spec Compliance
- RFC/spec references cited in conditions match the actual requirement
- Sender-vs-receiver validation distinction respected (suite validates senders)
- JSON schemas use `additionalProperties: false` for sender validation — the schema condition throws on unknown fields, but the **caller** should invoke it with `ConditionResult.WARNING` so unknown fields are warnings, not test failures
- When specs are ambiguous, flag it rather than assuming one interpretation
- **Spec version targeting**: prefer final specification > implementers draft > numbered draft. Only reference working-group drafts when the code explicitly targets a draft spec variant
- **Spec library exclusions**: when the diff adds or changes an entry under `excluded` in `library/specs/manifest.json`, open the prefix's `LogEntryHelper` URL and confirm the reason is true of that URL. `scripts/spec_library.py seed` guesses the entry and can guess wrong; `LogEntryHelper_UnitTest` accepts any excluded prefix whatever the reason says, so review is the only check. An IETF or OIDF document at an immutable URL with a published `.txt`, `.xml` or `.zip` source must be a `documents` entry with its text synced, not excluded
- **Unknown elements**: when specs require ignoring unknown elements, maintain a list of expected keys and warn (not fail) about unexpected ones — this catches common typos (e.g., "claim" instead of "claims")
- **Strictness balance for error paths**: enforce error checks where clients must recover from the error (e.g., expired access tokens), but for error-path responses specifically (e.g., error response format after rejecting a bad JAR signature), the response format may be less critical than the rejection itself — use WARNING rather than FAILURE for error-response formatting checks

### Test Design Principles
- **Invalid test values** must be "invalid only in the intended way" — e.g., a bad JWS signature should still be valid base64url with the correct length. Either use a valid value from a different client or deliberately invalidate a known good value in a targeted way
- **JWT `aud` values**: test both array and string formats unless the spec explicitly prohibits one
- **Random strings** (state, nonce, jti, etc.):
  - Character set: use base64url plus `.` and `~`; avoid non-URL-safe, control, or non-ASCII characters unless explicitly allowed or the value is user-visible
  - When receiving: warn about potential interoperability issues with non-standard characters; fail where specs permit it
  - Length: normal tests should use specification-example lengths; include at least one "sensibly large" test (e.g., 512 characters for JWS-based values)
  - Check that received values exceeding the longest value sent in happy-flow tests trigger a warning

### Security
- Extra scrutiny for JWT, JWK, DPoP, mTLS, and crypto-related changes
- No accidental weakening of validation (e.g., removing required checks)
- OWASP top 10 concerns (injection, XSS) in any HTTP-handling code
- **New or changed REST endpoints under `/api/**` must have corresponding security tests** in `scripts/run-security-tests.py`. Any added `@GetMapping`/`@PostMapping`/`@RequestMapping` handler (or change to an existing one's auth) that ships without them is a finding. The tests should cover, as applicable: unauthenticated access is rejected (401); share-link / private-link tokens cannot reach endpoints outside their allow-list (401/403); the owner/admin can access their own resource (200); and an unknown *or* unauthorized resource id returns the same not-found response (404, no existence leak). Use a short timeout on any long-poll/blocking endpoint so the suite stays fast.

### Timestamp and Duration Validation
- When validating any time-based value, always check **both bounds** — a missing bound means the conformance suite won't catch an implementation that produces nonsensical values:
  - `iat`: must not be in the future (allow clock skew); if the token should be freshly issued, must not be too far in the past; at minimum, must not be before ~2012 (the JWT spec era)
  - `exp`: must not be in the past (allow clock skew); must not be unreasonably far in the future (e.g., more than ~50 years)
  - `nbf`: must not be unreasonably far in the future or past
  - `expires_in`: must be positive; must not be zero or unreasonably large (e.g., 50 years of seconds)
- This applies to any protocol field carrying a timestamp or duration, not just JWTs
- Check that clock skew allowances are reasonable (typically a few minutes, not hours)

### API Compatibility
- Any change to a REST endpoint's URL, method, request parameters, or response shape may be a breaking change for external API users — flag explicitly
- Removing or renaming fields in JSON responses breaks callers relying on those fields
- Adding required request parameters or changing optional ones to required is breaking
- Changing HTTP status codes or error response formats might be breaking
- Non-breaking additions (new optional response fields, new optional query params) are fine but worth noting
- In particular, changes to run-tests.sh may be a sign of a breaking change for external users - for example a variant changing name

### Agent Portability
- New or changed repository guidance, skills and reusable agent workflows must be provider-neutral and usable by Codex as well as Claude Code. Flag a new Claude-only implementation or a dependency on a proprietary tool/plugin without a documented, workable equivalent or fallback as an important finding.
- Keep shared skills, helpers and supporting files as tracked regular files in `.agents/skills/<name>/` at the applicable project scope. `.claude/skills/<name>` is only a same-name relative compatibility symlink (no regular files or nested implementation directories there). The CI guard checks committed skill trees, and the local pre-commit hook checks the index; neither can prove semantic portability. Do not duplicate implementations in other provider-specific directories such as commands, agents, workflows, rules or hooks. A thin adapter outside `.claude/skills/` is acceptable only if it delegates to shared behavior and its provider-specific purpose is documented. Review whether claimed Claude support still has a discoverable alias where needed.
- Prefer capability-based wording, standard file or CLI interfaces, and explicit handling when tools, credentials, parallel reviewers or artifact delivery are unavailable. Genuinely provider-specific settings and thin adapters may remain provider-specific, but must be scoped, documented and not be necessary for a shared workflow to operate.
- Require evidence of discovery and a bounded invocation or equivalent fixture on both Codex and Claude for shared workflow changes; distinguish tests actually run from unsupported capabilities or untested providers.

### Git Hygiene
- Commits should be logical and complete — no "fix" commits that correct earlier commits in the same MR (these should be squashed/fixup'd before review)
- Clean, meaningful commit messages following [best practices](https://chris.beams.io/posts/git-commit/)
- Branch should be rebased onto latest origin/master
- No add-then-remove or add-then-revert commit pairs — an abandoned approach is dropped from the series, not reverted on top

### Scope
- No unnecessary changes outside the purpose of the PR
- Cross-cutting changes not needed by the MR's issue are a finding; check the "Deliberate non-features" section of AGENTS.md before accepting any "improvement"
