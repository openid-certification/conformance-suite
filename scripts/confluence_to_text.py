#!/usr/bin/env python3
"""Fetch a Confluence page through the REST API and write it as numbered plain text.

    confluence_to_text.py fetch <base-url> <page-id> <out-dir>   # writes page.json and image attachments
    confluence_to_text.py text <page.json> <out.txt>             # renders page.json's export_view

A manifest `source_url` is <base-url>/rest/api/content/<page-id>?expand=version,history,ancestors,body.export_view,body.storage

scripts/spec_library.py uses this for manifest versions whose source_format is "confluence".

Headings are numbered by their position and nesting ("1.", "1.1.", ...), whatever heading tag
the page starts at. A heading that already starts with a
number ("6.1 Perfil") keeps that number. Standard library only.
"""
import hashlib
import html
import json
import os
import re
import sys
import urllib.parse
import urllib.request
from html.parser import HTMLParser

UA = {"User-Agent": "conformance-suite-spec-library/1.0"}
EXPAND = "version,history,ancestors,body.export_view,body.storage"
BLOCK = {"p", "div", "li", "tr", "table", "ul", "ol", "pre", "blockquote", "br", "h1", "h2", "h3", "h4", "h5", "h6"}


def http_get(url):
    with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=120) as resp:
        return resp.read()


def source_url(base, page_id):
    return "%s/rest/api/content/%s?expand=%s" % (base.rstrip("/"), page_id, EXPAND)


IMAGE_NAME_RE = re.compile(r"^[^/\\\x00-\x1f]+\.(?:png|jpe?g|gif|svg|webp)$", re.I)


def attachment(src, page_url, page_id):
    """(file name, URL) of an image attached to the page, or None for any other image (an emoticon, an
    image on another site). The page's text decides what is fetched and where it is written, so only
    an https attachment download on the page's own host is fetched, and only under a plain image
    file name. An attachment of another page is an error: the stored source would lack a diagram."""
    url = urllib.parse.urlsplit(html.unescape(src))
    host = urllib.parse.urlsplit(page_url).hostname
    if url.scheme != "https" or not host or url.hostname != host or "/download/attachments/" not in url.path:
        return None
    if "/download/attachments/%s/" % page_id not in url.path:
        raise ValueError("image attached to another page: %r" % url.path)
    name = urllib.parse.unquote(url.path.rsplit("/", 1)[-1])
    if not IMAGE_NAME_RE.match(name) or name.startswith("."):
        raise ValueError("unexpected attachment file name: %r" % name)
    return name, url.geturl()


def save_source(raw, out, page_url, get=http_get):
    """Store the REST response as page.json in `out`, with the images attached to the page that its
    export_view embeds. Nothing is written unless every image was fetched. Returns the sha256 of each
    image by file name."""
    page = json.loads(raw)
    view = page["body"]["export_view"]["value"]
    found = [attachment(src, page_url, page["id"]) for src in re.findall(r"""<img[^>]+src=["']([^"']+)["']""", view)]
    urls = {}
    for name, url in filter(None, found):
        if urls.setdefault(name, url) != url:
            raise ValueError("two different images named %r: %s and %s" % (name, urls[name], url))
    files = {"page.json": raw}
    for name, url in urls.items():
        files[name] = get(url)
    os.makedirs(out, exist_ok=True)
    for name, data in files.items():
        with open(os.path.join(out, name), "wb") as f:
            f.write(data)
    return {name: hashlib.sha256(data).hexdigest() for name, data in sorted(files.items()) if name != "page.json"}


def fetch(base, page_id, out):
    url = source_url(base, page_id)
    raw = http_get(url)
    for name in save_source(raw, out, url):
        print("attachment", name)
    print("fetched", page_id, len(raw), "bytes")


class Render(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.out, self.buf, self.counters = [], [], [0] * 6
        self.levels = []
        self.skip = self.pre = 0
        self.code_edge = False
        self.heading = None
        self.marker = None
        self.lists, self.cells, self.row = [], None, None

    def flush(self):
        text = "".join(self.buf)
        self.buf = []
        if not self.pre:
            text = re.sub(r"\s+", " ", text).strip()
        if text:
            if self.marker:
                text = self.marker + text
            self.marker = None
            self.out.append(text)

    def handle_starttag(self, tag, attrs):
        a = dict(attrs)
        if tag in ("style", "script") or "toc-macro" in (a.get("class") or ""):
            self.skip += 1
        if self.skip:
            if tag == "div" and self.skip and "toc-macro" not in (a.get("class") or ""):
                self.skip += 1
            return
        if tag == "code":
            self.code_edge = True
        if re.fullmatch(r"h[1-6]", tag):
            self.flush()
            self.heading = int(tag[1])
        elif tag in ("ul", "ol"):
            self.flush()
            self.lists.append([tag, 0])
        elif tag == "li":
            self.flush()
            if self.lists:
                self.lists[-1][1] += 1
                kind, n = self.lists[-1]
                marker = "%d. " % n if kind == "ol" else "- "
                if self.cells is not None:
                    self.cells.append(" " + marker)
                else:
                    # Held until the item's first text is flushed, so "<li><p>text</p></li>" is one line.
                    # Indented at every depth: only a heading starts a line with a number in column 0.
                    self.marker = "  " * len(self.lists) + marker
        elif tag == "tr":
            self.flush()
            self.row = []
        elif tag in ("td", "th"):
            self.cells = []
        elif tag == "pre":
            self.flush()
            self.pre += 1
        elif tag == "br":
            (self.cells if self.cells is not None else self.buf).append(" " if self.cells is not None else "\n" if self.pre else " ")
        elif tag == "img":
            self.buf.append("[image: %s]" % (a.get("alt") or a.get("src", "").split("/")[-1].split("?")[0]))
        elif tag in BLOCK and self.cells is None:
            self.flush()

    def handle_endtag(self, tag):
        if self.skip:
            if tag in ("style", "script", "div"):
                self.skip -= 1
            return
        if tag == "code":
            self.code_edge = True
        if re.fullmatch(r"h[1-6]", tag) and self.heading:
            level = self.heading
            title = re.sub(r"\s+", " ", "".join(self.buf)).strip()
            self.buf, self.heading = [], None
            # A heading that starts with a number keeps it as its section number: the signing proposal
            # numbers its own headings ("6.3.1 Clientes (firmante)").
            own = re.match(r"(\d+(?:\.\d+)*)\.?\s+(\S.*)", title)
            if not title:
                return
            # A heading's depth is the number of shallower headings open above it, not its tag: a page
            # whose top level is <h2>, or that goes from <h2> to <h4>, still numbers 5, 5.1, 5.2.
            while self.levels and self.levels[-1] >= level:
                self.levels.pop()
            if own:
                parts = [int(n) for n in own.group(1).split(".")][:6]
                self.levels = (self.levels + [0] * 6)[:len(parts) - 1] + [level]
                self.counters = parts + [0] * (6 - len(parts))
                self.out.append("\n%s.  %s" % (own.group(1), own.group(2)))
            else:
                self.levels.append(level)
                depth = len(self.levels)
                self.counters[depth - 1] += 1
                for i in range(depth, 6):
                    self.counters[i] = 0
                self.out.append("\n%s.  %s" % (".".join(str(c) for c in self.counters[:depth]), title))
        elif tag in ("ul", "ol"):
            self.flush()
            if self.lists:
                self.lists.pop()
        elif tag in ("td", "th") and self.cells is not None:
            self.row.append(re.sub(r"\s+", " ", "".join(self.cells)).strip())
            self.cells = None
        elif tag == "tr" and self.row is not None:
            self.out.append("| " + " | ".join(self.row) + " |")
            self.row = None
        elif tag == "pre":
            text = "".join(self.buf).strip("\n")
            self.buf = []
            self.pre -= 1
            if text:
                self.out.append("\n".join("    " + line for line in text.split("\n")))
        elif tag in BLOCK and self.cells is None:
            self.flush()

    def handle_data(self, data):
        if self.skip:
            return
        target = self.cells if self.cells is not None else self.buf
        # A page shows inline code in another font, so "el<code>serialNumber</code>" reads as two
        # words; plain text needs a space to keep the identifier whole.
        if self.code_edge and not self.pre and target and target[-1][-1:].isalnum() and (data[:1].isalnum() or data[:1] == "_"):
            target.append(" ")
        self.code_edge = False
        target.append(data)


def render(view):
    r = Render()
    r.feed(view)
    r.flush()
    body = "\n\n".join(r.out)
    body = re.sub(r"\n{3,}", "\n\n", body)
    body = re.sub(r"(?m)( \|)\n\n(?=\| )", r"\1\n", body)  # rows of one table on consecutive lines
    return body.lstrip("\n").rstrip() + "\n"


def page_text(raw):
    """The numbered plain text of a page, given the bytes of its REST response."""
    page = json.loads(raw)
    return "%s\n\n%s" % (page["title"], render(page["body"]["export_view"]["value"]))


def text(page_json, out):
    with open(page_json, "rb") as f:
        body = page_text(f.read())
    with open(out, "w", encoding="utf-8") as f:
        f.write(body)
    print("wrote", out, len(body), "chars")


if __name__ == "__main__":
    if len(sys.argv) == 5 and sys.argv[1] == "fetch":
        fetch(*sys.argv[2:])
    elif len(sys.argv) == 4 and sys.argv[1] == "text":
        text(*sys.argv[2:])
    else:
        sys.exit(__doc__)
