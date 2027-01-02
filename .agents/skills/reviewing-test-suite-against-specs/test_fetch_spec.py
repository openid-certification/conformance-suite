import importlib.util
import os
import tempfile
import unittest

_spec = importlib.util.spec_from_file_location(
    "fetch_spec", os.path.join(os.path.dirname(os.path.abspath(__file__)), "fetch-spec.py"))
fs = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(fs)


def headings_of(text):
    with tempfile.NamedTemporaryFile("w", suffix=".txt", delete=False, encoding="utf-8") as f:
        f.write(text)
    try:
        return fs.headings(f.name)
    finally:
        os.unlink(f.name)


class HeadingsTest(unittest.TestCase):
    def test_title_may_start_with_a_code_literal(self):
        self.assertEqual([("5.8", "aud of a Request Object")],
                         headings_of("5.8. aud of a Request Object\n\nbody\n"))

    def test_wrapped_body_lines_are_not_headings(self):
        self.assertEqual([], headings_of("2.0 roles map to the following\n60 minutes.\n"))

    def test_indented_list_items_are_not_headings(self):
        self.assertEqual([], headings_of("   1. The JWT MUST contain\n"))

    def test_long_joined_title_is_kept(self):
        # OID4VCI 1.0 section 14.4 is 120 characters once its continuation line is joined.
        title = ("Relationship between the Credential Issuer Identifier in the Metadata and the Issuer "
                 "Identifier in the Issued Credential")
        self.assertEqual([("14.4", title)],
                         headings_of("14.4.  Relationship between the Credential Issuer Identifier in the\n"
                                     "       Metadata and the Issuer Identifier in the Issued Credential\n\n   body\n"))

    def test_xml2rfc_wrapped_title_is_joined(self):
        self.assertEqual([("3.3.4", "Identifying Credentials Being Issued Throughout the Issuance Flow")],
                         headings_of("3.3.4.  Identifying Credentials Being Issued Throughout the Issuance\n"
                                     "        Flow\n\n   body\n"))


class HtmlToTextTest(unittest.TestCase):
    def test_rfc2629_heading_split_over_two_lines_becomes_one_line(self):
        raw = ('<a name="rfc.section.3.1.2.1"></a><h3>3.1.2.1.&nbsp;\nAuthentication Request</h3>\n'
               '<p>An Authentication Request is\nan OAuth 2.0 Authorization Request</p>')
        text = fs.html_to_text(raw)
        self.assertIn("3.1.2.1. Authentication Request\n", text)
        self.assertEqual([("3.1.2.1", "Authentication Request")], headings_of(text))

    def test_numbered_lines_in_a_code_block_are_indented_not_headings(self):
        raw = ('<p>Some example URIs are:</p>\n<pre class="highlight"><code>1. https://mtls.dh.example.com/api\n'
               '2. https://tls.dh.example.com/complex\n</code></pre>\n<h2>2. Terminology</h2>')
        text = fs.html_to_text(raw)
        self.assertIn("\n   1. https://mtls.dh.example.com/api\n   2. https://tls.dh.example.com/complex\n", text)
        self.assertEqual([("2", "Terminology")], headings_of(text))

    def test_list_items_are_indented_not_headings(self):
        text = fs.html_to_text("<p>Steps:</p><ol><li>1. first</li><li><p>2. second</p></li></ol>")
        self.assertIn("\n   1. first\n", text)
        self.assertIn("\n   2. second\n", text)
        self.assertEqual([], headings_of(text))

    def test_paragraph_line_breaks_are_collapsed(self):
        self.assertIn("is an OAuth", fs.html_to_text("<p>An Authentication Request is\nan OAuth 2.0 request</p>"))

    def test_numbered_lines_inside_a_paragraph_are_not_headings(self):
        # AuthZEN 7.2.1: a markdown list the source never rendered as <ol>, so the numbered lines
        # are hard line breaks inside one <p>.
        raw = ("<p>There are two types of errors, and they are handled differently:\n"
               "1. Transport-level errors, or errors that pertain to the entire payload.\n"
               "2. Errors in individual evaluations.</p>")
        self.assertEqual([], headings_of(fs.html_to_text(raw)))

    def test_paragraph_collapse_leaves_a_list_it_swallowed_alone(self):
        # An unclosed <p> before a list: the paragraph match runs on to the next </p>, and the
        # list items must keep their own lines and indentation.
        raw = "<p>Steps:<ol><li>1. first</li><li>2. second</li></ol><p>Done.</p>"
        text = fs.html_to_text(raw)
        self.assertIn("\n   1. first\n", text)
        self.assertIn("\n   2. second\n", text)

    # html_to_text strips only the start/end of the whole document, so a heading must not be
    # first for its leading indentation to be exercised by the test.
    LEADING_CONTENT = "<p>Front matter.</p>\n"
    # xml2rfc-v3 pages indent <hN> itself and put its content on the next line, wrapped in
    # <a> elements for the number and title (unlike rfc2629's <h3>NUM.&nbsp;\nTITLE</h3>).
    V3_HEADING = ('<section>\n         <h3 id="x">\n'
                  '<a href="#section-5.8" class="section-number selfRef">5.8. </a>'
                  '<a href="#name-aud" class="section-name selfRef"><code>aud</code> of a Request Object</a>\n'
                  '         </h3>\n<p>body</p></section>')

    def test_indented_v3_style_heading_with_nested_tags(self):
        self.assertEqual([("5.8", "aud of a Request Object")],
                         headings_of(fs.html_to_text(self.LEADING_CONTENT + self.V3_HEADING)))

    def test_indented_v3_style_single_line_heading(self):
        raw = self.LEADING_CONTENT + (
               '      <h2 id="y"><a class="section-number selfRef">2. </a>'
               '<a class="section-name selfRef">Terminology</a></h2>')
        self.assertEqual([("2", "Terminology")], headings_of(fs.html_to_text(raw)))

    def test_indented_toc_entry_is_not_double_counted(self):
        toc = ('<li>\n            <p><a href="#section-5.8">5.8</a>.  '
               '<a href="#name-aud">aud of a Request Object</a></p></li>\n')
        self.assertEqual([("5.8", "aud of a Request Object")],
                         headings_of(fs.html_to_text(self.LEADING_CONTENT + toc + self.V3_HEADING)))


class TagUsesTest(unittest.TestCase):
    def test_section_tag(self):
        self.assertEqual([("8.1.1", None)], fs.tag_uses("OIDSSF", 'call(X.class, "OIDSSF-8.1.1");'))

    def test_item_suffix_is_kept_apart_from_its_section(self):
        source = '"FAPI2-SP-FINAL-5.3.3.1-5", "FAPI2-SP-FINAL-5.3.3.1", "FAPI2-SP-FINAL-5.2.1-3.2"'
        self.assertEqual([("5.3.3.1", "5"), ("5.3.3.1", None), ("5.2.1", "3.2")],
                         fs.tag_uses("FAPI2-SP-FINAL", source))

    def test_item_on_a_section_without_a_dot(self):
        self.assertEqual([("3", "3")], fs.tag_uses("PAR", '"PAR-3-3"'))

    def test_longer_prefix_and_fragment_style_tags_are_not_matched(self):
        source = '"FAPI2-SP-FINAL-5.1", "FAPI2-SP-5.3.3.1-2.5.1", "FAPI2-SPX-5.2"'
        self.assertEqual([], fs.tag_uses("FAPI2-SP", source))

    def test_prefix_as_count_tags_prints_it(self):
        source = '"PAR-3-3", "PAR-2.1"'
        (prefix,) = fs.tags_by_prefix(["PAR-"], source)
        self.assertEqual([("3", "3"), ("2.1", None)], fs.tag_uses(prefix, source))


class TagsByPrefixTest(unittest.TestCase):
    PREFIXES = ["PAR-", "HAIP-", "ISO18013-5-", "ISO18013-7-", "KSA", "KSA-OF-1", "OID4VCI-1FINALA-"]

    def test_registered_prefixes_are_read_from_spec_links(self):
        source = 'specLinks.put("PAR-", "https://x#section-");\n\t\tspecLinks.put("KSA", "https://y");'
        self.assertEqual(["PAR-", "KSA"], fs.registered_prefixes(source))

    def test_item_on_a_dotless_section_stays_with_its_prefix(self):
        self.assertEqual({"PAR-": ["PAR-3-3"], "HAIP-": ["HAIP-5-5"]},
                         fs.tags_by_prefix(self.PREFIXES, 'x("PAR-3-3", "HAIP-5-5")'))

    def test_prefix_ending_in_a_number_is_not_split(self):
        self.assertEqual({"ISO18013-5-": ["ISO18013-5-8.3", "ISO18013-5-9.1.2-4"]},
                         fs.tags_by_prefix(self.PREFIXES, '"ISO18013-5-8.3", "ISO18013-5-9.1.2-4"'))

    def test_longest_prefix_wins(self):
        self.assertEqual({"KSA-OF-1": ["KSA-OF-1-5.2"], "KSA": ["KSA-3.1"]},
                         fs.tags_by_prefix(self.PREFIXES, '"KSA-OF-1-5.2", "KSA-3.1"'))

    def test_appendix_tags_are_counted(self):
        self.assertEqual({"OID4VCI-1FINALA-": ["OID4VCI-1FINALA-F.1"]},
                         fs.tags_by_prefix(self.PREFIXES, '"OID4VCI-1FINALA-F.1"'))

    def test_registered_key_that_is_a_whole_tag(self):
        self.assertEqual({"KSA": ["KSA"], "KSA-OF-1": ["KSA-OF-1"]},
                         fs.tags_by_prefix(self.PREFIXES, 'x("KSA", "KSA-OF-1")'))

    def test_named_fragment(self):
        self.assertEqual({"CDR-": ["CDR-request-object", "CDR-http-headers"]},
                         fs.tags_by_prefix(["CDR-"], '"CDR-request-object", "CDR-http-headers"'))

    def test_profile_names_are_not_tags(self):
        source = '@PublishTestModule(profile = "FAPI-CIBA-ID1")\n\tcertProfile = "KSA-OB";'
        self.assertEqual({}, fs.tags_by_prefix(["FAPI-CIBA-", "KSA"], source))

    def test_other_strings_are_not_tags(self):
        source = '"HAIP-", "KSAx", "FOO-1.2", "PAR- endpoint", "PAR-/x"'
        self.assertEqual({}, fs.tags_by_prefix(self.PREFIXES, source))


class DirectoryArgumentsTest(unittest.TestCase):
    def test_overlapping_directories_read_each_file_once(self):
        with tempfile.TemporaryDirectory() as outer:
            inner = os.path.join(outer, "conditions")
            os.mkdir(inner)
            with open(os.path.join(inner, "A.java"), "w", encoding="utf-8") as f:
                f.write('"PAR-2.1"')
            self.assertEqual(['"PAR-2.1"'], list(fs.java_sources(outer, inner, inner + os.sep)))

    def test_missing_directory_is_an_error_naming_it(self):
        with tempfile.TemporaryDirectory() as real:
            with self.assertRaises(SystemExit) as raised:
                fs.cmd_count_tags([real, os.path.join(real, "no-such-dir")])
        self.assertIn("no-such-dir", str(raised.exception.code))


if __name__ == "__main__":
    unittest.main()
