---
name: reviewing-test-suite-against-specs
description: Use when asked whether a whole conformance-suite test family (a spec's plans, e.g. SSF/CAEP, AuthZEN, Federation, VCI) is correct and complete against its specifications, has missing or wrong test cases, or is ready to launch a certification programme — not for reviewing a branch diff (that is the openid-review skill).
---

# Reviewing a test family against its specs

Deep, whole-family audit of one test family in this repository. Answers three questions: which tests are **wrong**, which are **missing**, and whether the plans are **ready for certification**. Output is a verdict-first report, published as an artifact, backed by verbatim spec clauses and hand-verified file references.

Paths below are relative to the repository root. The helper script is `.claude/skills/reviewing-test-suite-against-specs/fetch-spec.py` (Python 3 stdlib only). Put spec text that is not already in library/specs/ and other working files under `tmp/spec-review/<family>/` (`tmp/` is gitignored) or the session scratchpad.

## Step 1 — Inventory the family (you, before any fan-out)

- Package under `src/main/java/net/openid/conformance/<family>/`: plans (`@PublishTestPlan`), modules, conditions, variants, `*_UnitTest` files.
- **Shared and inherited code.** Families rarely live in one package. Find what the abstract module classes extend (`grep -n 'extends' <family>/*.java`) and which condition/sequence packages they import (`grep -rhoE '^import net\.openid\.conformance\.(condition|sequence|fapi2spfinal|...)\.[A-Za-z0-9_.]+;' <family>/ | sort | uniq -c`). VCI, for example, keeps most of its behaviour in `condition/as/VCI*`, `condition/client/VCI*`, `fapi2spfinal/VCI*ProfileBehavior` and the FAPI2 base classes. The reviewer briefs must name those files explicitly or the reviewers will not look there.
- Requirement-link prefixes in `src/main/java/net/openid/conformance/export/LogEntryHelper.java` (`specLinks`). Count which prefixes the family actually uses with a regex that allows hyphens inside the prefix — `grep -rhoE '"[A-Za-z0-9-]+-[0-9]+(\.[0-9]+)*"' <family>/ | sed -E 's/"(.*)-[0-9]+(\.[0-9]+)*"/\1/' | sort | uniq -c` — because `OID4VCI-1FINAL-8.2` style tags are missed by a single-hyphen pattern. Note **which document version each prefix links to**; this is the single most common source of wrong anchors. Bare `"SSF"` strings are not tags.
- CI: the family's function in `.gitlab-ci/run-tests.sh` (`grep -n 'make.*Tests()'` to get the exact casing, e.g. `makeSsfTests`, `makeVcTests`) — grep it for **every** config path it names (families spread configs over `scripts/test-configs-<family>/`, `scripts/test-configs-rp-against-op/`, and the private repo `../conformance-suite-private/`); `.gitlab-ci/expected-{failures,skips}-<family>.json` (read every entry's comment; wildcard `variant: "*"` entries can mask real bugs); the `<family>_test` job in `.gitlab-ci.yml`. Report which mechanism governs the untested-module report: the `--show-untested-test-modules` flag in run-tests.sh, or `scripts/run-test-plan.py` stripping the family's modules unconditionally (the latter makes the flag moot; it does this for OID4VCI wallet modules).
- Recent history: `git log --oneline -- src/main/java/.../<family> | head -60`.
- Certification state of each plan: whether it overrides `TestPlan.certificationProfileName(VariantSelection)`. Without a non-empty override the server returns 422 for a certification package and the plan must set `certifiable = false` and its display name must carry exactly one of: `(not part of certification program)` (never), `(not part of certification program - use the <X> plan to certify)` (route exists elsewhere), `(not currently part of certification program - please email certification@oidf.org)` (may open later). An alpha plan (`alpha = true`) writes these as `(alpha version - not part of certification program …)`. Record which each plan carries; a plan that says "use the X plan to certify" where X itself has no profile is a finding.
- Certification status outside the repo: start from `https://openid.net/how-to-certify-your-implementation/` and use `fetch-spec.py links <url> <substring>` to get the family page's real URL (the text converter drops hrefs, and the URL patterns vary: `ssf_testing`, `federation_testing`, but `conformance-testing-for-openid-for-verifiable-credential-issuance`). Also check the WG GitHub repo's issues/PRs for `certification`, `conformance`, `profile`. Do not guess URLs.

## Step 2 — Get the spec text verbatim

Start from `library/specs/manifest.json`: it maps every `LogEntryHelper` tag prefix to the checked-in text of the **linked** version (and a `latest` snapshot where one exists) under `library/specs/`. Those files are numbered plain text (`grep -n '^8\.3\.  ' <file>`). ISO documents are in `../conformance-suite-private/library/iso/` when that checkout exists. Only fetch what the library does not have — a newer draft than its `latest`, anything in the manifest's `excluded` list (third-party profiles, and OIDF documents the code links at a mutable working-group URL such as `CAEPIOP-`), an RFC the code does not tag — and put those under `tmp/spec-review/<family>/specs` as below. Do not re-fetch a document the library already holds.

Never review from WebFetch summaries or memory. For anything the library does not hold, fetch it as plain text:

```bash
S=.claude/skills/reviewing-test-suite-against-specs/fetch-spec.py
python3 $S fetch \
  vci-ID2 https://openid.net/specs/openid-4-verifiable-credential-issuance-1_0-ID2.html \
  --out tmp/spec-review/vci/specs
python3 $S diff-headings tmp/spec-review/vci/specs/vci-ID2.txt \
  library/specs/openid/openid-4-verifiable-credential-issuance-1_0.txt
python3 $S map-tags OID4VCI-1FINAL src/main/java/net/openid/conformance/vci10issuer \
  library/specs/openid/openid-4-verifiable-credential-issuance-1_0.txt
python3 $S links https://openid.net/how-to-certify-your-implementation/ verifiable
```

`diff-headings` and `map-tags` both take plain file paths, so a `library/specs/...` file works exactly like a freshly fetched one — vci-final and rfc9449 are already in the library, so the example above only fetches the older ID2 draft and diffs/maps it against the library's stored Final text. `map-tags` only matches numeric tags, so appendix tags (`OID4VCI-1FINALA-F.1`, `HAIPA-D.1`) are reported as "no tags" rather than mapped; list them with `grep -rhoE '"[A-Za-z0-9-]+A-[A-Z](\.[0-9]+)*"'` and check each against the text's `Appendix X.` headings by hand — that is how a tag citing a non-existent appendix gets found.

The library's `linked` text is the version LogEntryHelper links to; fetch only the latest published version on openid.net (Final > Implementer's Draft > WG draft) when the library has no `latest` or it is stale. When the linked version is already Final, still fetch the errata working-group head of that same major version (`-1_0-wg-draft`) and `diff-headings` it against the library text, even if the library's `latest` is a later major version (OID4VCI's `latest` is the 1.1 draft, a renumbered document): zero drift is a result worth reporting, and any drift is a finding. Published openid.net URLs follow `openid-<spec>-1_0-final.html`, `-ID2.html`, `-ID1.html`, `-NN.html` (numbered draft), and bare `-1_0.html` (latest alias; recommend the immutable form when they are identical). Working-group draft URLs are not guessable — read them out of the spec repo's README (`curl -s https://raw.githubusercontent.com/openid/<Repo>/main/README.md | grep -oE 'https://openid\.github\.io/[^ )]+'`); repos publish `-1_0-wg-draft` (errata) and `-1_1-wg-draft` separately, and renamed repos leave redirect stubs that fetch as a six-line page. Read the HTTP status line `fetch` prints (a 404 page still converts to text; on an error the script deletes any stale file of that name). The MUST/SHOULD counts are a sanity signal, not a measure.

For an IETF draft the code links that the library holds only the linked revision of, find the current revision from the datatracker page (`fetch <name>-dt https://datatracker.ietf.org/doc/<draft-name>/` then grep `Latest revision`) and fetch `https://www.ietf.org/archive/id/<draft-name>-NN.txt` for the current revision (the library already has the linked one; diff against that). Then find which revision the **certification target** pins. Read it from the spec's own "Pre-Final" / "versions mentioned here" section (OID4VCI 14.x, HAIP 9.4) or from the published HTML, not from the References section of a library text: texts rendered from XML (`source_format` `xml` / `zip-xml` in the manifest) re-resolve their IETF bibliography at render time, so their References list the I-D revision current on the render date, not the one the document pins. A profile's "versions mentioned here override" clause wins. The linked version is right if it matches the pinned one, whatever the datatracker says.

Run `diff-headings` between versions, then `map-tags` for each prefix the family uses against every fetched version. Point `map-tags` at every directory that carries the family's tags, not only `<family>/`: shared code (`fapi2spfinal/VCI*`, `sequence/client/*VCI*`, `condition/as/*`) holds tags too, and a prefix shared with another family (HAIP, SDJWT) needs a copied subset of the family's files so the other family's uses are not swept in. Reading the table: a `—` in every column is a section that does not exist at all (usually a typo such as 7.2.1 for 7.2, or a pre-Final section number); a `—` in one column, or titles that differ across columns, is version drift and the link lands on the wrong text. Hand the table to the reviewers. `headings` output is tab-separated (number, title); it ignores indented numbered lines so RFC list items are not mistaken for sections.

## Step 3 — Fan out four reviewers in parallel

Use the brief in `reviewer-brief.md`, one Agent per dimension, all read-only, all given the spec file paths and the explicit file list from Step 1 (including the shared code):

1. **Role A** (suite emulates the counterparty, tests the real server/issuer/transmitter/PDP).
2. **Role B** (suite emulates the server, tests the real client/wallet/receiver). This reviewer must also look at the **emulated side**, but only for defects that make a correct implementation fail, hang, or be misled (an AS that issues tokens after a failed client authentication, a token response missing a REQUIRED field the wallet needs next, a transaction id that is never invalidated). The emulator is allowed to be non-conformant on purpose and does not need polishing beyond what drives the scenario (AGENTS.md, "Emulated side vs side under test"); cosmetic deviations in what it sends are not findings. In the VCI run the load-bearing findings were of the first kind.
3. **Payload / profile validation** (event or credential payloads, the certification/interop profile, sibling specs like RISC or SD-JWT VC), including the version-drift question from Step 2 and, where the suite mints artefacts, whether the minted artefacts are themselves conformant.
4. **Infrastructure**: CI coverage matrix (which modules and variant values never run), unit-test coverage per condition, config fields read vs declared vs `src/main/resources/static/js/config-field-catalog.json`, module summaries, open GitLab issues/MRs (`~/.gitlab-token` if present, read-only), TODOs, docs, ownership.

Each reviewer returns: wrong checks (severity, file:line, verbatim clause), missing tests (clause + feasibility), anchor errors, unit-test gaps, spec ambiguities.

## Step 4 — Verify before you report

Subagent line numbers are unreliable even when the brief tells them to grep: in the VCI run all four reviewers cited wrong lines for some findings (one cited line 371 of a 70-line file). Before publishing, open the source for **every critical finding** and confirm the behaviour and the clause yourself. Cite `file:line` only where you verified it; otherwise cite the file. Also confirm publication status of any draft you name (curl the URL), and say which library-internal claims (e.g. what multipaz or an Authlete decoder swallows) you did not re-check.

## Step 5 — Report, publish, remember

Follow `report-contract.md`, which owns the section order. Its two rules: problems and clean results never share a section, and every finding carries an id and a suggested action. Publish as an HTML artifact: start from `report-template.html` in this directory (it carries the page structure, the section anchors and a light/dark stylesheet shared by every family's report) and fill its placeholders; load `artifact-design` first, and keep the template's tokens rather than restyling, so sibling reports look alike. Save a `project` memory note with the verdict and blocker list, linked to sibling reviews.

## Common mistakes

| Mistake | Fix |
|---|---|
| Grepping `static/` for the requirement-link map | It is `LogEntryHelper.java` |
| Reviewing only the family package | Trace base classes and imported condition packages (Step 1) |
| Counting tags with a single-hyphen regex | Use the hyphen-tolerant grep in Step 1 |
| Fetching only the main spec | Fetch every tagged prefix and the underlying RFCs |
| Treating the newest IETF draft as the target | The target is the revision the Final spec or profile pins |
| Linking to a WG head that has moved on | `diff-headings` published vs linked; recommend the immutable URL |
| Guessing WG-draft or certification-page URLs | Repo README and `links` on the how-to-certify page |
| Assuming the emulator is right | Check whether a correct implementation survives the emulator; report only defects that break one, not every deviation |
| Treating a skip as harmless | A skip that lets a mandatory behaviour go unexercised under the selected profile is a certification gap (AGENTS.md, "Skips vs failures") |
| Proposing a fix that was already rejected | Check "Deliberate non-features" in AGENTS.md before suggesting it |
| Reporting subagent line numbers unverified | Step 4 |
| Burying "checked, fine" notes among the findings | Problem sections hold only problems; clean results go in the report's last section |
| A finding with no action, or several bundled as "smaller points" | One id, one action each; if the action is "none" it is not a finding |
| Calling a behaviour undocumented or unenforced without reading the family's openid.net testing page | Step 1 fetches it; quote what it says before alleging a gap in documentation or programme process |
| Listing a tag as a wrong anchor when it lands on relevant text | That is a disputed reading (a wrong-test or missing-check finding), not an anchor error |
| Proposing a test the profile itself rules out | Read the profile's notes on what the harness does not require before proposing one |
| Grading a MUST as WARNING because "the check exists" | Severity must match clause strength; a WARNING is a pass at certification |
| "Missing" list without feasibility | Say which need a real trigger, multi-tenant setup, or a WG decision |
| Trusting a green pipeline as coverage | Build the module × variant matrix; check what the untested report strips |
