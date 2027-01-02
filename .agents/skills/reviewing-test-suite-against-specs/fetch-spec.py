#!/usr/bin/env python3
"""Download specifications as greppable plain text and inspect their section numbering.

Python 3 stdlib only. Writes into the current working directory (or --out).

Usage:
  fetch-spec.py fetch NAME URL [NAME URL ...]        # download + convert, write NAME.txt
  fetch-spec.py headings FILE.txt                    # print numbered section headings (tab-separated)
  fetch-spec.py diff-headings A.txt B.txt            # show where numbering diverges
  fetch-spec.py map-tags PREFIX SRC_DIR SPEC.txt...  # every "PREFIX-x.y" tag in SRC_DIR -> heading per spec
  fetch-spec.py count-tags SRC_DIR...                # requirement tags per registered prefix (run from the repo root)
  fetch-spec.py links URL [SUBSTRING]                # print the hrefs on a page (html_to_text drops them)

Examples:
  fetch-spec.py fetch ssf-final https://openid.net/specs/openid-sharedsignals-framework-1_0-final.html \
                      rfc8935 https://www.rfc-editor.org/rfc/rfc8935.txt
  fetch-spec.py diff-headings caep-interop-id1.txt caep-interop-wg.txt

A 404 page converts to text like anything else, so check the HTTP status line
printed by `fetch` before trusting a file. On an HTTP error any stale NAME.txt from an
earlier run is deleted so a later diff-headings cannot silently compare against it.

The MUST/SHOULD counts are a sanity signal only (a 6-line "spec moved" page shows 0);
FAPI documents use lower-case "shall", which is counted too.
"""
import html
import os
import re
import sys
import urllib.error
import urllib.request

# The dot after the number is required: it separates "5.8. aud of a Request Object" from a
# wrapped body line such as "2.0 roles map to...".
HEADING_RE = re.compile(r"^(\d+(?:\.\d+)*)\.\s+(\S.*)$")


def html_to_text(raw: str) -> str:
    s = re.sub(r"<script.*?</script>", "", raw, flags=re.S)
    s = re.sub(r"<style.*?</style>", "", s, flags=re.S)
    # Every heading element starts its own line at column 0, whatever indentation or line
    # breaks the source puts around it: rfc2629 pages wrap <h3>NUM.&nbsp;\nTITLE</h3>, while
    # xml2rfc-v3 pages indent <hN> itself and put NUM/TITLE (each wrapped in <a>/<code>) on the
    # next line. Nested tags are left for the generic tag-stripping below; only whitespace here.
    s = re.sub(r"<h([1-6])\b[^>]*>(.*?)</h\1>",
               lambda m: "\n" + re.sub(r"(?:\s|&nbsp;|&#160;)+", " ", m.group(2)).strip() + "\n",
               s, flags=re.S)
    # Code blocks and list items are indented, as xml2rfc indents figures and lists in RFC text,
    # so headings() skips a literal "1. https://..." example line the same way it skips RFC list items.
    s = re.sub(r"<pre\b[^>]*>(.*?)</pre>",
               lambda m: "\n" + "\n".join("   " + line for line in m.group(1).split("\n")) + "\n",
               s, flags=re.S)
    s = re.sub(r"<li\b[^>]*>", "\n   ", s)
    # Inside a paragraph a newline is whitespace, so a source line break before "1. Transport-level
    # errors ..." (AuthZEN 7.2.1, a list the source never marked up) does not start a new line
    # that headings() would take for a section. A paragraph left unclosed before a block element
    # matches through to the next </p>; its block content is left as it is.
    block = re.compile(r"<(?:p|div|pre|ol|ul|li|h[1-6]|table|section|dl|dt|dd|blockquote)\b", re.I)
    s = re.sub(r"<p\b[^>]*>(.*?)</p>",
               lambda m: m.group(0) if block.search(m.group(1)) else re.sub(r"\s*\n\s*", " ", m.group(0)),
               s, flags=re.S)
    s = re.sub(r"<(br|/p|/div|/li|/h\d|/tr|/pre|/dd|/dt|/section)[^>]*>", "\n", s)
    s = re.sub(r"<[^>]+>", "", s)
    s = html.unescape(s)
    s = s.replace("¶", "")  # pilcrow anchors in rfc-style html
    s = re.sub(r"[ \t]+\n", "\n", s)
    s = re.sub(r"\n\s*\n+", "\n\n", s)
    return s.strip() + "\n"


def fetch(name: str, url: str, out_dir: str) -> None:
    req = urllib.request.Request(url, headers={"User-Agent": "fetch-spec/1.0"})
    try:
        with urllib.request.urlopen(req, timeout=60) as resp:
            status = resp.status
            body = resp.read().decode("utf-8", errors="replace")
    except urllib.error.HTTPError as e:
        stale = os.path.join(out_dir, f"{name}.txt")
        if os.path.exists(stale):
            os.remove(stale)
            print(f"{name}\tHTTP {e.code}\t{url}\t(not written; stale {stale} removed)")
        else:
            print(f"{name}\tHTTP {e.code}\t{url}\t(not written)")
        return
    text = body if url.endswith(".txt") else html_to_text(body)
    path = os.path.join(out_dir, f"{name}.txt")
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)
    musts = len(re.findall(r"\bMUST\b|\bSHALL\b|\bREQUIRED\b|\bshall\b", text))
    shoulds = len(re.findall(r"\bSHOULD\b|\bRECOMMENDED\b|\bshould\b", text))
    print(f"{name}\tHTTP {status}\t{len(text.splitlines())} lines\tMUST/SHALL/REQUIRED={musts}\tSHOULD/RECOMMENDED={shoulds}\t{path}")


def headings(path: str):
    out = []
    with open(path, encoding="utf-8") as f:
        lines = f.read().split("\n")
    for i, line in enumerate(lines):
        # Indented numbered lines are list items ("   1. The JWT MUST ..."), not headings:
        # RFC text puts section headings at column 0 and the HTML converter strips indents.
        if line[:1].isspace():
            continue
        m = HEADING_RE.match(line.rstrip())
        if not m:
            continue
        num, title = m.group(1), m.group(2).strip()
        # xml2rfc wraps a long title onto indented continuation lines, ended by the blank
        # line that always follows a heading.
        for cont in lines[i + 1:]:
            if not cont.strip() or not cont[:1].isspace():
                break
            title += " " + cont.strip()
        # Skip table-of-contents-looking lines with page numbers or dotted leaders
        if re.search(r"\.{3,}|\s\d+$", title):
            continue
        out.append((num, title))
    # A heading may appear twice (ToC + body); keep the first occurrence per number+title
    seen, uniq = set(), []
    for num, title in out:
        key = (num, title.lower())
        if key in seen:
            continue
        seen.add(key)
        uniq.append((num, title))
    return uniq


def cmd_headings(path: str) -> None:
    for num, title in headings(path):
        print(f"{num}\t{title}")


def cmd_diff(a: str, b: str) -> None:
    ha = {num: title for num, title in headings(a)}
    hb = {num: title for num, title in headings(b)}
    nums = sorted(set(ha) | set(hb), key=lambda n: [int(x) for x in n.split(".")])
    print(f"{'section':<10}{os.path.basename(a):<45}{os.path.basename(b)}")
    diverged = 0
    for n in nums:
        ta, tb = ha.get(n, "—"), hb.get(n, "—")
        if ta.lower() != tb.lower():
            diverged += 1
            print(f"{n:<10}{ta[:43]:<45}{tb[:43]}")
    print(f"\n{diverged} section numbers differ in title or presence. "
          "Any requirement tag whose number is in this list may link to the wrong text.")


def tag_uses(prefix: str, source: str):
    """(section, item) for each requirement tag with this prefix in a piece of Java source.
    A tag may name one item of a list in its section ("FAPI1-ADV-5.2.2-14", or a sub-item
    "-14.1"); item is None when it does not. The log link goes to the section. The prefix may be
    given with or without its trailing hyphen, so one copied from count-tags ("PAR-") works."""
    tag_re = re.compile(r'"' + re.escape(prefix.rstrip("-")) + r'-(\d+(?:\.\d+)*)(?:-(\d+(?:\.\d+)?))?"')
    return [(m.group(1), m.group(2)) for m in tag_re.finditer(source)]


SPEC_LINKS = "src/main/java/net/openid/conformance/export/LogEntryHelper.java"
# String literals, except the value of a `profile = "FAPI-CIBA-ID1"` or `certProfile = "KSA-OB"`
# annotation member: those name a profile and can start with a registered prefix.
STRING_RE = re.compile(r'(?<!rofile = )"([^"\\\n]+)"')
# What may follow a registered prefix: a section, an appendix or a named fragment
# ("CDR-request-object"), then optionally a list item. Deliberately loose: an inventory that
# counts a stray string costs a glance, one that drops a profile loses a document from the audit.
TAG_REST_RE = re.compile(r"[A-Za-z0-9][A-Za-z0-9._-]*$")


def is_tag(literal: str, prefix: str) -> bool:
    rest = literal[len(prefix):]
    if not rest:
        # The key itself, where it is a whole tag ("KSA", "KSA-OF-1") and not a stem ("PAR-").
        return not prefix.endswith("-")
    if not prefix.endswith("-"):
        if not rest.startswith("-"):
            return False
        rest = rest[1:]
    return bool(TAG_REST_RE.match(rest))


def registered_prefixes(links_source: str):
    """The keys of LogEntryHelper.specLinks, e.g. "PAR-", "ISO18013-5-", "KSA"."""
    return re.findall(r'specLinks\.put\(\s*"([^"]+)"', links_source)


def tags_by_prefix(prefixes, source: str) -> dict:
    """Requirement tags in a piece of Java source, grouped by the longest registered prefix each
    starts with, which is how LogEntryHelper resolves them. The prefix cannot be read off the tag
    alone: "PAR-3-3" is section 3 item 3 of PAR-, while "ISO18013-5-8.3" is section 8.3 of
    ISO18013-5-."""
    found: dict = {}
    for literal in STRING_RE.findall(source):
        prefix = max((p for p in prefixes if literal.startswith(p)), key=len, default=None)
        if prefix and is_tag(literal, prefix):
            found.setdefault(prefix, []).append(literal)
    return found


def require_dirs(paths) -> None:
    missing = [p for p in paths if not os.path.isdir(p)]
    if missing:
        sys.exit("not a directory: " + ", ".join(missing))


def java_sources(*src_dirs: str):
    """The Java sources under the given directories, apart from the file that registers the
    prefixes. A file reached through two overlapping directories is read once."""
    seen = set()
    for src_dir in src_dirs:
        for root, _dirs, files in os.walk(src_dir):
            for fn in files:
                path = os.path.realpath(os.path.join(root, fn))
                if not fn.endswith(".java") or path.endswith(SPEC_LINKS) or path in seen:
                    continue
                seen.add(path)
                with open(path, encoding="utf-8", errors="replace") as f:
                    yield f.read()


def cmd_count_tags(src_dirs) -> None:
    """Count the requirement tags under the given directories per registered prefix."""
    require_dirs(src_dirs)
    with open(SPEC_LINKS, encoding="utf-8") as f:
        prefixes = registered_prefixes(f.read())
    totals: dict = {}
    for source in java_sources(*src_dirs):
        for prefix, tags in tags_by_prefix(prefixes, source).items():
            totals.setdefault(prefix, []).extend(tags)
    if not totals:
        print(f"no tags with a prefix registered in {SPEC_LINKS}")
        return
    width = max(len(p) for p in totals) + 2
    print(f"{'prefix':<{width}}{'uses':>6}{'distinct':>10}")
    for prefix in sorted(totals, key=lambda p: -len(totals[p])):
        print(f"{prefix:<{width}}{len(totals[prefix]):>6}{len(set(totals[prefix])):>10}")


def cmd_map_tags(prefix: str, src_dir: str, specs) -> None:
    """Grep requirement tags like "OIDSSF-8.1.1" out of Java sources and show the heading each
    section number resolves to in every spec version given. A '—' means the section does not
    exist in that version: the log link is broken or points at the wrong text."""
    require_dirs([src_dir])
    counts: dict = {}
    distinct_tags = set()
    for source in java_sources(src_dir):
        for section, item in tag_uses(prefix, source):
            counts[section] = counts.get(section, 0) + 1
            distinct_tags.add((section, item))
    if not counts:
        print(f"no \"{prefix.rstrip('-')}-x.y\" tags under {src_dir}")
        return
    tables = [(os.path.basename(p), {n: t for n, t in headings(p)}) for p in specs]
    width = max(len(prefix) + 1 + len(n) for n in counts) + 2
    header = f"{'tag':<{width}}{'uses':>5}  " + "  ".join(f"{name[:34]:<36}" for name, _ in tables)
    print(header)
    missing = 0
    for num in sorted(counts, key=lambda n: [int(x) for x in n.split(".")]):
        cells = []
        for _name, table in tables:
            title = table.get(num)
            if title is None:
                missing += 1
            cells.append(f"{(title or '—')[:34]:<36}")
        print(f"{prefix.rstrip('-') + '-' + num:<{width}}{counts[num]:>5}  " + "  ".join(cells))
    print(f"\n{len(distinct_tags)} distinct tags citing {len(counts)} distinct sections; "
          f"{missing} section/version cells have no such section.")


def cmd_links(url: str, needle: str = "") -> None:
    """Print href targets and link text from a page; html_to_text discards them, which
    makes index pages such as openid.net/how-to-certify-your-implementation/ useless
    for finding the family's certification page."""
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 fetch-spec/1.0"})
    with urllib.request.urlopen(req, timeout=60) as resp:
        body = resp.read().decode("utf-8", errors="replace")
    seen = set()
    for m in re.finditer(r'<a\s[^>]*href="([^"]+)"[^>]*>(.*?)</a>', body, flags=re.S | re.I):
        href, text = m.group(1), re.sub(r"<[^>]+>|\s+", " ", m.group(2)).strip()
        if needle and needle.lower() not in (href + " " + text).lower():
            continue
        if href in seen:
            continue
        seen.add(href)
        print(f"{href}\t{text[:80]}")


def main(argv) -> int:
    if len(argv) < 2 or argv[1] in ("-h", "--help"):
        print(__doc__)
        return 0
    cmd = argv[1]
    if cmd == "fetch":
        args = argv[2:]
        out_dir = "."
        if "--out" in args:
            i = args.index("--out")
            out_dir = args[i + 1]
            del args[i:i + 2]
        if len(args) % 2 or not args:
            print("fetch needs NAME URL pairs", file=sys.stderr)
            return 2
        os.makedirs(out_dir, exist_ok=True)
        for name, url in zip(args[::2], args[1::2]):
            fetch(name, url, out_dir)
        return 0
    if cmd == "headings" and len(argv) == 3:
        cmd_headings(argv[2])
        return 0
    if cmd == "diff-headings" and len(argv) == 4:
        cmd_diff(argv[2], argv[3])
        return 0
    if cmd == "map-tags" and len(argv) >= 5:
        cmd_map_tags(argv[2], argv[3], argv[4:])
        return 0
    if cmd == "count-tags" and len(argv) >= 3:
        cmd_count_tags(argv[2:])
        return 0
    if cmd == "links" and len(argv) in (3, 4):
        cmd_links(argv[2], argv[3] if len(argv) == 4 else "")
        return 0
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv))
