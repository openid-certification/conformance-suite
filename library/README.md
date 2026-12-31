# Specification library

Reference copies of the specifications the conformance suite tests against, for people and
LLM tooling to grep. **The published URL is authoritative**; these files exist so a requirement
tag such as `OID4VP-1FINAL-8.3` can be resolved to text without fetching anything.

## specs/

`specs/manifest.json` maps every prefix in `LogEntryHelper.specLinks` to a document here or to
the reason it is not included. Each document has a `linked` version (what `LogEntryHelper`
links to; `LogEntryHelper_UnitTest` fails if the two drift) and, where a successor is being
drafted, a `latest` version (a dated snapshot). `LogEntryHelper_UnitTest` hashes every stored
file, `linked` and `latest` alike; it is only the *freshness* of `latest` that is unenforced —
nothing checks whether a newer draft has appeared upstream.

All texts are numbered plain text: find a section with `grep -n '^8\.3\.  ' <file>`.

- `specs/ietf/`: RFCs and Internet-Drafts, byte-for-byte from rfc-editor.org / ietf.org.
- `specs/openid/`: OpenID Foundation specifications. Where openid.net publishes a `.txt` it is
  stored as-is; otherwise the published XML source was rendered with
  `xml2rfc --text --no-pagination` (network access needed: the sources include their bibliography
  from xml2rfc.ietf.org), so the text is the suite's rendering of OIDF's source, not
  an OIDF artefact. Because the bibliography is resolved at render time, the References section
  of such a text names the IETF draft revision current on the render date, not the revision the
  published document cites; read pinned draft revisions from the document's own "pre-final"
  clause or from the published HTML, not from these References. The manifest records the
  source URL, its sha256, the XML `docName` and the xml2rfc version.
- `specs/cmf/`: Chile Open Finance (CMF) specifications, which are Confluence pages in
  Spanish. See "CMF (Chile Open Finance)" below.

## Every cited text is held in the library

Adding a prefix to `LogEntryHelper.specLinks` means adding a copy of the text it cites to the
library, in the same merge request (or, for a private text, in a `conformance-suite-private`
merge request merged first):

- publicly, under `specs/`, as a `documents` entry in the manifest; or
- in the private repository, under `../conformance-suite-private/library/`, with an
  `excluded` entry `{"private": "<dir>"}` naming its directory. Use this when public
  redistribution of the text is not permitted (ISO texts, for example).

This applies to anything a requirement tag links to, including an ecosystem profile on a wiki
and an issue in an issue tracker: published pages are edited in place, moved and withdrawn,
and the copy is the record of what the suite was written against.

A text that is not in English is held in its original language, which stays authoritative,
with an English working translation beside it (a `translation` version in the manifest) that
keeps the same section numbers, heading order, tables, lists and code blocks. The translation
says at its top that it is unofficial and where the original came from, and this README
records how it was made and checked.

The `excluded` entries that carry a reason string instead of `{"private": ...}` are the
prefixes that predate this rule and have no copy. They are a closed list, repeated in
`LogEntryHelper_UnitTest`, which fails if a reason-string entry is added. The list only
shrinks: importing one of those texts removes its prefix from both places.

## Manifest fields

- `documents.<id>.prefixes`: the `LogEntryHelper.specLinks` prefixes this document answers for.
- `documents.<id>.link_url`: the URL (fragment stripped) `LogEntryHelper` links to; must match
  every one of those prefixes' URLs.
- `documents.<id>.versions[]`:
  - `role`: `linked` (exactly one per document, required), `latest`, or `translation` (an
    English working translation of the `linked` text, written by hand; it has only `file`,
    `sha256` and `translates_sha256`, the hash of the `linked` text it was made from. `sync`
    records both but never fetches or replaces the file, and `check` and the unit test fail
    when `translates_sha256` is no longer the `linked` version's hash).
  - `file`: path under `specs/`, e.g. `ietf/rfc6749.txt`.
  - `source_url`: where `sync` fetches the source from.
  - `source_format`: `txt` (stored as fetched, no rendering), `zip-xml`, `xml`, `md`,
    `github-md` (a `.tar.gz` of a repository at a pinned commit; needs `path`, below), or
    `confluence` (a Confluence REST API response, rendered by `scripts/confluence_to_text.py`).
  - `sha256`: hash of the stored file; filled in by `sync`.
  - `fetched`: the date `sync` last wrote the file.
  - For rendered versions (every format except `txt`), `sync` also records `source_sha256`
    (hash of the fetched source, before rendering), `doc_name` (the XML `docName`, for humans;
    not compared against anything) and `generator` (the `xml2rfc --version` string).
  - `published_url` (optional): the page to cross-check rendered headings against, when it
    differs from `link_url`. For a `github-md` snapshot this is the working-group draft page,
    which moves with every merge while `source_url` pins one commit: the cross-check holds only
    while the page is built from that commit, so re-rendering an old snapshot fails with a
    heading mismatch. Refresh to the commit the page currently shows instead.
  - `path` (required for `github-md` only): the markdown file's path inside the tarball's
    top-level directory.
- `excluded.<prefix>`: `{"private": "<dir>"}` for a text held in the `conformance-suite-private`
  repository, where `<dir>` is its directory relative to that repository's root; or, only for
  the closed list of prefixes that have no copy, a reason string.

## CMF (Chile Open Finance)

The CMF publishes its specifications as Confluence pages at
`https://openfinancechile.atlassian.net/wiki` (space `OFAC`), readable without a login through
the REST API. It edits pages in place without changing the version label, and it rebuilt the
space on 1 June 2026, so every page shows Confluence version 1: the `fetched` date and the
hashes in the manifest identify a text, not its label.

| Document | Prefix | Page id | Status when fetched (2026-12-31) |
|---|---|---|---|
| `cmf-dcr-1.1.0-consultation-2026-12` | `CMF-DCR-` | 856490024 | v1.1.0, proposal in the public consultation opened 22 December 2026; not in force |
| `cmf-security-profile-1.0.0` | `CMF-SP-` | 435749300 | v1.0.0, in force |
| `cmf-http-signatures-consultation-2026-12` | `CMF-HTTPSIG-` | 856490414 | proposal in the public consultation opened 22 December 2026; no version label, not in force |

For each document `specs/cmf/` holds:

- `<doc>.es.txt`: the Spanish text, numbered and rendered from the page's `export_view` by
  `scripts/confluence_to_text.py`. Headings are numbered by position (a heading that already
  starts with a number keeps it); requirement tags cite these numbers. A heading's depth is
  its nesting, not its tag, so a page that skips a heading level still gets consecutive
  numbers. Appendix A of the signing proposal, which has no number of its own, is section 10.
- `<doc>.en.txt`: the English working translation.
- `source/<doc>/page.json`: the REST response the text was rendered from, with the images the
  page embeds (sequence diagrams, which the text shows only as `[image: ...]`). `sync` rewrites
  these when it renders the text; an image a refreshed page no longer embeds is left behind for
  you to `git rm`. In the manifest `source_sha256` is the hash of `page.json` and
  `source_images` the hash of each image; `check` and the unit test verify them, and `check`
  also rejects a file in the directory that the manifest does not name. The response is not
  byte-stable between fetches, so compare the rendered text, not `source_sha256`, to see
  whether a page changed. Only images attached to the page itself are fetched; `sync` fails on
  a page that embeds an attachment of another page.
- List items are indented in the text, so a line that starts with a number in column 0 is
  always a heading.
- Where the page sets inline code directly against a word ("el`serialNumber`"), the text has a
  space between them, so an identifier is never joined to the word before it.

DCR is held as the v1.1.0 proposal, which is expected to be adopted largely as it stands; v1.0.1
(page 435749475), in force when this was fetched, is not held. Its sections 5, 6 and 7 are
sections 6, 7 and 8 of v1.1.0. The same consultation proposes v1.1.0 of Grant Management and
Rich Authorization Requests. They are not held: nothing cites them. In DCR v1.1.0 the page
itself puts registration update, query and revocation (4.2 to 4.4 in v1.0.1) under "Flujo de
registro DCR - POST /register", as 5.2 to 5.4; the text follows the page. The x-jws-signature message
signing profile that the signing proposal would replace is no longer readable without a login.

Fragments on these pages are the heading text, not a section number, so each cited section
needs a `specSectionLinks` entry in `LogEntryHelper`. The fragment is the one in the table of
contents of the page as a browser shows it (`#Requisitos-de-seguridad`), not the heading id in
`page.json`, which uses an older form: the heading with its spaces as hyphens, percent-encoded,
and `.1`, `.2`, ... on a heading the page repeats (`#Requisitos.1` is section 6.3 of the
security profile). `LogEntryHelper_UnitTest` derives each fragment from the held Spanish text
and fails on an entry that differs, and on a `CMF-` tag cited in `src/main/java` whose section
has no entry. Every section of the security profile has an entry; the two consultation
proposals have entries only for the sections cited so far, since their pages will be replaced
when the texts are adopted. The signing proposal's headings carry their own numbers, which
are part of the fragment (`#6.1-Perfil`).

### Translations

The translations were made by Claude (Fable 5.2) and checked by Codex (codex-cli 0.180.0),
which compared each English text with the Spanish section by section for mistranslations,
omissions, additions and normative keywords stronger or weaker than the source. No Spanish
reader has reviewed them. Treat them as an aid to reading the Spanish, and quote the Spanish
when a requirement's exact wording matters.

- DCR and the security profile define no requirement keywords. The translations use: "deberá" /
  "debe" = MUST; "no deberá" / "no podrá" / "prohibido" / "queda prohibido" / "se prohíbe" =
  MUST NOT (written "is prohibited (MUST NOT)" where the Spanish is a statement); "debería" =
  SHOULD; "podrá" / "puede" = MAY. Text that is not clearly normative, including the plain
  future ("será obligatorio"), is translated plainly with no keyword.
- The signing proposal defines its own terms in its section 3 by reference to the ISO
  Directives, Part 2, and the translation follows it: "deberá" = shall, "no deberá" = shall
  not, "debería" = should, "podrá" = may, "puede" = can. Present-tense "debe" / "deben", which
  it does not define, is "must".
- Identifiers, field names, HTTP details, code blocks and image placeholders are not
  translated, and errors in the source ("software statements asertion", "Strong customer
  Authorization") are kept. A CMF term is followed by the Spanish in parentheses where a reader
  may need to find it in the original.
- "Cliente" in the security profile means the OAuth client except in "Autenticación Reforzada
  de Cliente" (sections 4.1.2 and 4.1.3), which describes authenticating the end user and is
  translated "Strong Customer Authentication".

Codex reported no findings on DCR v1.1.0 or the signing proposal, and six on the security
profile. Changed as a result: "Client" corrected to "Customer" in the strong authentication term;
MUST NOT added to two "Prohibido" table cells; "créditos" translated as "credit products".
Left as they are: the Spanish terms in parentheses (reported as additions), and one "deben"
in section 3.1 of the security profile, which describes what the FAPI 2.0 profiles are
designed to do, is not a requirement of this profile, and is translated "have to".

To refresh a text: `python3 scripts/spec_library.py sync --refresh-linked <doc>`. If the
Spanish text changes, `sync` fails, naming the translation, and goes on failing, as do `check`
and the unit test, while the manifest ties the translation to the old text: revise the
translation against the new text, bring the "Fetched" date in its header up to date, delete
its `sha256` from the manifest and run `sync --only <doc>` to record its hash against the new
text. Deleting the hash is the statement that the translation matches the new text, including
when nothing in it needed to change. To correct a translation whose Spanish has not changed, edit it, delete its
`sha256` from the manifest and run `sync --only <doc>`. To add another CMF page, add its prefix to
`LogEntryHelper.specLinks` and a `documents` entry by hand, copying an existing one (`seed`
does not recognise Confluence); `python3 scripts/confluence_to_text.py` prints how to build the
`source_url`.

## Privately held documents

People with access to the `conformance-suite-private` repository will find these under
`../conformance-suite-private/library/` (the manifest's `{"private": ...}` entries give each
directory; `library/README.md` there describes the layout):

- `iso/`: ISO/IEC texts, which cannot be redistributed publicly.

Nothing in this repository reads the private directory, so `LogEntryHelper_UnitTest` confirms
that a private entry names a directory, not that the directory exists or is current.

## profiles/

Ecosystem profile documents that have no stable public URL and are linked from
`LogEntryHelper` directly.

## Updating

`sync` needs Python 3.12 or later (it extracts tarballs with `filter="data"`) and, for
rendered formats, xml2rfc and mmark on `PATH`:

    nix --extra-experimental-features 'nix-command flakes' shell nixpkgs#xml2rfc nixpkgs#mmark
    python3 scripts/spec_library.py check                # offline consistency check (superset of the unit test)
    python3 scripts/spec_library.py sync                 # fetch whatever the manifest lists and the tree lacks
    python3 scripts/spec_library.py sync --refresh DOC          # re-fetch DOC's `latest` snapshot
    python3 scripts/spec_library.py sync --refresh-linked DOC   # replace the `linked` text (LogEntryHelper moved to a new version)

Without nix, `library/Dockerfile` provides the same tools at the versions the manifest records
(Python 3.12, xml2rfc 3.34.0, mmark 2.2.48); the repository is mounted, so the manifest and the
texts land in the working tree as with a local run:

    docker build -t cts-spec-library library/
    docker run --rm -v "$PWD:/work" cts-spec-library check
    docker run --rm -v "$PWD:/work" cts-spec-library sync --refresh-linked DOC

`sync` needs outbound network access in either case: the sources come from rfc-editor.org,
ietf.org, openid.net, codeload.github.com and openfinancechile.atlassian.net, the heading cross-check reads the published page,
and xml2rfc fetches its bibliography from xml2rfc.ietf.org.

### Adding a specification

1. Add the prefix and URL to `LogEntryHelper.specLinks`.
2. Run `python3 scripts/spec_library.py seed`. It adds a manifest entry for every prefix the
   manifest lacks and prints what it added; entries already there are not touched. Look at the
   new entry: `seed` guesses the source from the URL (the first `.txt`/`.zip`/`.xml`/`.md` sibling
   openid.net serves), and the guess can be wrong. Where it finds no source it can import (a
   third-party page, an issue tracker, an openid.net document with no source sibling) it adds
   nothing for that prefix, says so and exits with status 1: add a `documents` entry by hand
   (for a Confluence page, see "CMF (Chile Open Finance)"),
   or place the text in the private repository and add a `{"private": "<dir>"}` entry (see
   "Every cited text is held in the library").
3. Run `python3 scripts/spec_library.py sync --only <doc-id>` (`seed` prints the command). It
   fetches or renders the text into `specs/` and writes `sha256` and `fetched` into the entry.
4. Commit `LogEntryHelper`, the manifest and the new text together. `LogEntryHelper_UnitTest`
   (or `check`, offline and faster) confirms nothing is missing.

The Docker image runs the same subcommands: replace `python3 scripts/spec_library.py` with
`docker run --rm -v "$PWD:/work" cts-spec-library`.

When an existing prefix moves to a new URL, edit the entry's `link_url` and `source_url` by hand
and run `sync --refresh-linked <doc-id>`. `seed --print` prints the manifest a fresh import would
produce, for rebuilding from scratch.

After refreshing a `latest` whose file name changes (sha-named wg-draft snapshots), `git rm`
the superseded file yourself; `check` lists files under `specs/ietf`, `specs/openid` or `specs/cmf` that no
manifest version references as orphans.

`LogEntryHelper_UnitTest` is the CI gate: prefix coverage, `link_url` drift, a `linked` version
per document, every file present with a matching sha256, every translation made from the
current `linked` text, and no `excluded` entry outside the closed list. `check` runs the same
rules in milliseconds, except the `excluded` ones, and additionally rejects orphan files, unknown `role` values, a `file` shared by two
versions, `file` paths outside `ietf/`, `openid/` or `cmf/`, and a translation whose section
numbers differ from those of the text it translates.
