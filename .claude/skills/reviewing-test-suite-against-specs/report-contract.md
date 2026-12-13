# Report contract

The published report has these parts, in this order. `report-template.html` lays them out as HTML with the anchors the table of contents expects; fill it rather than writing a page from scratch.

Two rules shape the whole page, so a reader scanning it sees at once where the problems are:

- **Problems and clean results never share a section.** Parts 3 to 11 hold only things that need attention. Anything that was checked and needs no change ("all tags resolve", "pipelines green", "this expected failure is the counterparty's fault", "this WARNING is defensible") goes in part 12, under the same sub-heading as the problem section it would otherwise sit in. A problem section with nothing in it says so in one line and points to part 12.
- **Every finding has an id and a suggested action.** Ids are a letter and a number: T (target), W (wrong test), M (missing check), C (missing case), A (anchor), I (infrastructure). One finding per id; do not bundle several under "smaller points". The action says what to change and, if the change waits on a working-group answer, what to do meanwhile and which question it waits on. "Ask the WG" alone is an action only when no code change is sensible before the answer; say so. If the honest action is "none", the item belongs in part 12.

1. **Verdict** — "Ready" or "Not yet", then one paragraph on why, then the three questions (missing? wrong? ready?) each answered in a sentence with counts and finding ids.
2. **Tally strip** — modules run in CI / total, variant values never run, unit-test coverage, negative tests on each role, wrong anchors, third-party counterparties.
3. **All findings and actions at a glance** — one table, most severe first: id (linked), severity, finding in a line, action in a line. Runs of minor findings may share a row, but the row still links every id in it and gives an action that holds for all of them. The table is sorted by severity; the detailed sections that follow stay in the order below.
4. **Certification target** — which document version the code implements, which one the log links point at, what openid.net says is certifiable, and whether the plans carry a certification profile. Only the contradictions and gaps appear here, one finding each; they come first among the detailed sections.
5. **Wrong tests: conformant implementations fail, hang or crash** — grouped by role. Each item: id, severity, title, what the code does, verbatim clause, the counter-reading where the text is ambiguous, action, file:line (verified) or file. Say plainly which are clear false failures and which depend on a reading.
6. **Missing checks: non-conformant implementations pass** — grouped by role, same shape; MUSTs graded WARNING/INFO that should be raised; sibling specs the suite tolerates without validating (e.g. RISC).
7. **Missing test cases by clause** — one table per role: id, clause, requirement, action, feasibility (yes / partly / needs real trigger / needs multi-tenant / WG decision).
8. **Requirement anchors pointing at the wrong section** — table: id, cited, where, problem, action. Include non-existent sections and prefixes linked to a moved draft. A tag that lands on relevant text whose reading is in dispute is not an anchor error.
9. **CI, unit tests, configuration** — coverage matrix table, then one finding per gap: never-run modules and variants, what a single lenient counterparty cannot show, expected-failure mechanics, untested conditions with logic, config fields read-but-undeclared / declared-but-unread / catalog orphans.
10. **Questions for the working group** — decisions that are not code: ambiguous clauses, profile scope, SLA values, which document to certify against. Each ends with the finding ids that wait on it.
11. **Suggested order of work** — by finding id: target document first, then false failures, then MUSTs to FAILURE, then value checks and negatives, then CI widening, then anchors and summaries.
12. **Checked and found fine** — everything verified that needs no change, grouped by the problem section each item would otherwise sit in (target, checks that looked wrong and are not, test cases considered and not proposed, anchors, infrastructure). One line each, the claim in bold first.
13. **Method and caveats** — what was reviewed, which claims were re-verified by hand, what was not checked, what was not changed, and that the actions are untested proposals.

Terminal summary: under 500 words, verdict first, the artifact link, the three headline groups, no code in prose.
