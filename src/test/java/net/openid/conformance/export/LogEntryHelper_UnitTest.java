package net.openid.conformance.export;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.commons.text.StringEscapeUtils;
import org.bson.Document;
import org.junit.jupiter.api.Test;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import net.openid.conformance.testmodule.OIDFJSON;

import static org.assertj.core.api.Assertions.assertThat;

public class LogEntryHelper_UnitTest {

	@Test
	public void brazilDcrRequirementLabelsUseVersion21ConfluenceHeadingAnchors() {
		LogEntryHelper helper = new LogEntryHelper(new Document(), new Gson());
		String spec = "https://openfinancebrasil.atlassian.net/wiki/spaces/OF/pages/1334116474/" +
			"EN+Open+Finance+Brasil+Dynamic+Client+Registration+-+v2.1.0#";

		assertThat(helper.getRequirementLink("BrazilOBDCR-6.1"))
			.isEqualTo(spec + "6.1.-Authorization-server");
		assertThat(helper.getRequirementLink("BrazilOBDCR-7.1-5"))
			.isEqualTo(spec + "7.1.-Authorization-server");
		assertThat(helper.getRequirementLink("BrazilOBDCR-7.1.1"))
			.isEqualTo(spec + "7.1.1.-Applying-Server-Defaults");
		assertThat(helper.getRequirementLink("BrazilOBDCR-9.3.2-4"))
			.isEqualTo(spec + "9.3.2.-Client-Maintenance---GET-%2Fregister---PUT-%2Fregister---" +
				"DELETE-%2Fregister");
	}

	@Test
	public void chileCmfRequirementLabelsUseConfluenceHeadingAnchors() {
		LogEntryHelper helper = new LogEntryHelper(new Document(), new Gson());
		String dcr = "https://openfinancechile.atlassian.net/wiki/spaces/OFAC/pages/856490024/" +
			"v1.1.0+-+Dynamic+Client+Registration#";
		String securityProfile = "https://openfinancechile.atlassian.net/wiki/spaces/OFAC/pages/435749300/" +
			"v1.0.0+-+Perfil+de+Seguridad+del+Sistema+de+Finanzas+Abiertas#";

		assertThat(helper.getRequirementLink("CMF-DCR-1"))
			.isEqualTo(dcr + "Descripci%C3%B3n-general");
		assertThat(helper.getRequirementLink("CMF-DCR-4.1"))
			.isEqualTo(dcr + "Registro-inicial-(RFC-7591)");
		assertThat(helper.getRequirementLink("CMF-DCR-5"))
			.isEqualTo(dcr + "Flujo-de-registro-DCR---POST-%2Fregister");
		assertThat(helper.getRequirementLink("CMF-DCR-5.2"))
			.isEqualTo(dcr + "Actualizaci%C3%B3n-de-registro-(RFC-7592)---DCM");
		assertThat(helper.getRequirementLink("CMF-DCR-6-2"))
			.isEqualTo(dcr + "Validaci%C3%B3n-del-Software-Statement-Assertion-(SSA)");
		assertThat(helper.getRequirementLink("CMF-DCR-7"))
			.isEqualTo(dcr + "Atributos-m%C3%ADnimos-del-registro-de-cliente");
		assertThat(helper.getRequirementLink("CMF-DCR-8-1"))
			.isEqualTo(dcr + "Requisitos-de-seguridad");
		assertThat(helper.getRequirementLink("CMF-SP-5"))
			.isEqualTo(securityProfile + "Pushed-Authorization-Requests-(PAR)");
		assertThat(helper.getRequirementLink("CMF-SP-6"))
			.isEqualTo(securityProfile + "Autenticaci%C3%B3n-de-Clientes-y-mTLS");
		assertThat(helper.getRequirementLink("CMF-SP-7"))
			.isEqualTo(securityProfile + "Scopes%2C-Claims-y-Rich-Authorization-Requests-(RAR)");
		assertThat(helper.getRequirementLink("CMF-SP-8"))
			.isEqualTo(securityProfile + "Consentimiento");
	}

	@Test
	public void brazilCibaRequirementLabelsUseBeta2ConfluenceHeadingAnchors() {
		LogEntryHelper helper = new LogEntryHelper(new Document(), new Gson());
		String spec = "https://openfinancebrasil.atlassian.net/wiki/spaces/OF/pages/2092204111/" +
			"EN+Open+Finance+Brasil+Client+Initiated+Backchannel+Authentication+-+v2.1.0-beta2#";

		assertThat(helper.getRequirementLink("BrazilCIBA-6.2.2"))
			.isEqualTo(spec + "6.2.2.-CIBA-delivery-modes");
		assertThat(helper.getRequirementLink("BrazilCIBA-6.2.6"))
			.isEqualTo(spec + "6.2.6.-requested_expiry-parameter-and-the-validity-period-of-the-" +
				"authentication-request-(expires_in)");
		assertThat(helper.getRequirementLink("BrazilCIBA-6.3.7"))
			.isEqualTo(spec + "6.3.7.-requested_expiry-parameter");

		Map<String, String> remainingAnchors = Map.ofEntries(
			Map.entry("BrazilCIBA-6.2.3", "6.2.3.-login_hint-parameter-and-user-identification"),
			Map.entry("BrazilCIBA-6.2.4", "6.2.4.-Client-registration-and-user_code-parameter"),
			Map.entry("BrazilCIBA-6.2.5", "6.2.5.-binding_message-parameter"),
			Map.entry("BrazilCIBA-6.2.8", "6.2.8.-PING-notifications-and-idempotency"),
			Map.entry("BrazilCIBA-6.3.2", "6.3.2.-Use-of-login_hint"),
			Map.entry("BrazilCIBA-6.3.4", "6.3.4.-Support-for-ping-mode"),
			Map.entry("BrazilCIBA-6.3.4.1", "6.3.4.1.-Use-of-poll-mode-as-fallback"),
			Map.entry("BrazilCIBA-6.3.5", "6.3.5.-Client-registration-and-user_code-parameter"),
			Map.entry("BrazilCIBA-6.3.6", "6.3.6.-binding_message-parameter"),
			Map.entry("BrazilCIBA-6.3.8", "6.3.8.-Dynamic-client-registration-(DCR/DCM)"));
		remainingAnchors.forEach((requirement, anchor) ->
			assertThat(helper.getRequirementLink(requirement)).isEqualTo(spec + anchor));
	}

	@Test
	public void brazilFapi22RequirementLabelsUseFinalConfluenceHeadingAnchors() {
		LogEntryHelper helper = new LogEntryHelper(new Document(), new Gson());
		String spec = "https://openfinancebrasil.atlassian.net/wiki/spaces/OF/pages/1675395195/" +
			"EN+Open+Finance+Brasil+Financial-grade+API+Security+Profile+-+v2.2.0#";

		assertThat(helper.getRequirementLink("BrazilOB22-5.1-4"))
			.isEqualTo(spec + "5.1.-Authorization-Server");
		assertThat(helper.getRequirementLink("BrazilOB22-5.1.1-1"))
			.isEqualTo(spec + "5.1.1.-ID-Token");
		assertThat(helper.getRequirementLink("BrazilOB22-5.2-9"))
			.isEqualTo(spec + "5.2.-Cliente-confidencial");
		assertThat(helper.getRequirementLink("BrazilOB22-6.2"))
			.isEqualTo(spec + "6.2.-Signing-algorithm-considerations");
		assertThat(helper.getRequirementLink("BrazilOB22-6.3"))
			.isEqualTo(spec + "6.3.-Encryption-algorithm-considerations");
	}

	@Test
	public void brazilFapi22SectionPrefixDoesNotMatchASeparateLongerSection() {
		LogEntryHelper helper = new LogEntryHelper(new Document(), new Gson());
		String spec = "https://openfinancebrasil.atlassian.net/wiki/spaces/OF/pages/1675395195/" +
			"EN+Open+Finance+Brasil+Financial-grade+API+Security+Profile+-+v2.2.0#";

		assertThat(helper.getRequirementLink("BrazilOB22-5.12"))
			.isEqualTo(spec + "5.12");
	}

	@Test
	public void sectionOnlyRequirementLinksToThatSection() {
		LogEntryHelper helper = new LogEntryHelper(new Document(), new Gson());

		assertThat(helper.getRequirementLink("RFC7517-1.1"))
			.isEqualTo(LogEntryHelper.specLinks.get("RFC7517-") + "1.1");
	}

	@Test
	public void trailingItemNumberIsDroppedSoTheLinkTargetsTheSection() {
		LogEntryHelper helper = new LogEntryHelper(new Document(), new Gson());
		String fapi2 = "https://openid.net/specs/fapi-security-profile-2_0-final.html#section-";

		assertThat(helper.getRequirementLink("FAPI2-SP-FINAL-5.3.2.2-5"))
			.isEqualTo(fapi2 + "5.3.2.2");
		assertThat(helper.getRequirementLink("FAPI2-SP-FINAL-5.3.2.1-5.1"))
			.isEqualTo(fapi2 + "5.3.2.1");
		assertThat(helper.getRequirementLink("HAIP-5-5"))
			.isEqualTo(LogEntryHelper.specLinks.get("HAIP-") + "5");
	}

	@Test
	public void longestMatchingPrefixWins() {
		LogEntryHelper helper = new LogEntryHelper(new Document(), new Gson());

		assertThat(helper.getRequirementLink("KSA-OF-1"))
			.isEqualTo(LogEntryHelper.specLinks.get("KSA-OF-1"));
	}

	@Test
	public void namedFragmentsContainingHyphensAreKept() {
		LogEntryHelper helper = new LogEntryHelper(new Document(), new Gson());

		assertThat(helper.getRequirementLink("CDR-request-object"))
			.isEqualTo(LogEntryHelper.specLinks.get("CDR-") + "request-object");
		assertThat(helper.getRequirementLink("CDR-levels-of-assurance-loas"))
			.isEqualTo(LogEntryHelper.specLinks.get("CDR-") + "levels-of-assurance-loas");
	}

	@Test
	public void sectionLinksTakePrecedenceAndCoverItemisedRequirements() {
		LogEntryHelper helper = new LogEntryHelper(new Document(), new Gson());
		Map<String, String> sections = LogEntryHelper.getSpecSectionLinks();

		assertThat(sections).isNotEmpty();
		sections.forEach((section, url) -> {
			assertThat(helper.getRequirementLink(section)).isEqualTo(url);
			assertThat(helper.getRequirementLink(section + "-3")).isEqualTo(url);
		});
	}

	private static final Pattern NUMBERED_HEADING = Pattern.compile("^((?:\\d+)(?:\\.\\d+)*)\\.\\s+(\\S.*)$");

	/**
	 * The fragment Confluence gives each numbered heading of a held text, by section number: the
	 * heading with its spaces as hyphens, percent-encoded, and ".1", ".2", ... on a repeated heading.
	 */
	private static Map<String, String> confluenceFragments(Path text) throws Exception {
		Map<String, String> fragments = new HashMap<>();
		Map<String, Integer> seen = new HashMap<>();
		for (String line : Files.readAllLines(text, StandardCharsets.UTF_8)) {
			Matcher heading = NUMBERED_HEADING.matcher(line);
			if (heading.matches()) {
				fragments.put(heading.group(1), confluenceFragment(heading.group(2), seen));
			}
		}
		return fragments;
	}

	private static String confluenceFragment(String title, Map<String, Integer> seen) {
		int earlier = seen.merge(title, 1, Integer::sum) - 1;
		return URLEncoder.encode(title.replace(' ', '-'), StandardCharsets.UTF_8)
			.replace("%28", "(").replace("%29", ")").replace("*", "%2A") + (earlier == 0 ? "" : "." + earlier);
	}

	private static final Pattern HTML_HEADING = Pattern.compile("<h[1-6][^>]*>(.*?)</h[1-6]>", Pattern.DOTALL);
	private static final Pattern HEADING_WITH_ITS_OWN_NUMBER = Pattern.compile("^(\\d+(?:\\.\\d+)*)\\.?\\s+\\S.*$");

	/**
	 * The same for a page whose headings carry their own numbers ("6.1 Perfil"): the number is part
	 * of the heading, so of the fragment, and the held text no longer has it as the page wrote it.
	 * Read from the stored page; a heading with no number has no section to cite it by.
	 */
	private static Map<String, String> confluenceFragmentsOfSelfNumberedPage(Path pageJson) throws Exception {
		String view = OIDFJSON.getString(JsonParser.parseString(Files.readString(pageJson, StandardCharsets.UTF_8))
			.getAsJsonObject().getAsJsonObject("body").getAsJsonObject("export_view").get("value"));
		Map<String, String> fragments = new HashMap<>();
		Map<String, Integer> seen = new HashMap<>();
		Matcher heading = HTML_HEADING.matcher(view);
		while (heading.find()) {
			String title = StringEscapeUtils.unescapeHtml4(heading.group(1).replaceAll("<[^>]+>", "")).replaceAll("\\s+", " ").trim();
			String fragment = confluenceFragment(title, seen);
			Matcher numbered = HEADING_WITH_ITS_OWN_NUMBER.matcher(title);
			if (numbered.matches()) {
				fragments.put(numbered.group(1), fragment);
			}
		}
		return fragments;
	}

	private static final Map<String, String> CMF_TEXTS = Map.of(
		"CMF-DCR-", "cmf/cmf-dcr-1.1.0-consultation-2026-12.es.txt",
		"CMF-SP-", "cmf/cmf-security-profile-1.0.0.es.txt",
		"CMF-HTTPSIG-", "cmf/source/cmf-http-signatures-consultation-2026-12/page.json");

	@Test
	public void chileCmfSectionLinksAreTheFragmentsOfTheHeldHeadings() throws Exception {
		List<String> problems = new ArrayList<>();
		for (Map.Entry<String, String> cmf : CMF_TEXTS.entrySet()) {
			Path held = SPEC_LIBRARY.resolve(cmf.getValue());
			Map<String, String> fragments = cmf.getValue().endsWith("page.json")
				? confluenceFragmentsOfSelfNumberedPage(held) : confluenceFragments(held);
			for (Map.Entry<String, String> link : LogEntryHelper.specSectionLinks.entrySet()) {
				if (link.getKey().startsWith(cmf.getKey())) {
					String section = link.getKey().substring(cmf.getKey().length());
					String expected = LogEntryHelper.specLinks.get(cmf.getKey()) + fragments.get(section);
					if (!expected.equals(link.getValue())) {
						problems.add(link.getKey() + ": is " + link.getValue() + " but section " + section + " of "
							+ cmf.getValue() + " gives " + (fragments.containsKey(section) ? expected : "no such section"));
					}
				}
			}
		}
		assertThat(problems).isEmpty();

		// As in each live page's table of contents.
		assertThat(confluenceFragments(SPEC_LIBRARY.resolve(CMF_TEXTS.get("CMF-SP-"))))
			.containsEntry("5.3", "Requisitos").containsEntry("6.3", "Requisitos.1")
			.containsEntry("7", "Scopes%2C-Claims-y-Rich-Authorization-Requests-(RAR)");
		assertThat(confluenceFragmentsOfSelfNumberedPage(SPEC_LIBRARY.resolve(CMF_TEXTS.get("CMF-HTTPSIG-"))))
			.containsEntry("1", "1.-Descripci%C3%B3n-general").containsEntry("6.1", "6.1-Perfil")
			.containsEntry("6.3.1", "6.3.1-Clientes-(firmante)").hasSize(23);
	}

	// A fragment on a CMF page is its heading text, so a tag with no specSectionLinks entry opens
	// the page at the top instead of at the section.
	@Test
	public void everyCitedChileCmfSectionHasASectionLink() throws Exception {
		LogEntryHelper helper = new LogEntryHelper(new Document(), new Gson());
		List<String> offenders = new ArrayList<>();
		try (Stream<Path> sources = Files.walk(Path.of("src", "main", "java"))) {
			for (Path source : sources.filter(p -> p.toString().endsWith(".java")).toList()) {
				Matcher literal = STRING_LITERAL.matcher(Files.readString(source));
				while (literal.find()) {
					String requirement = literal.group(1);
					if (CMF_TEXTS.keySet().stream().anyMatch(p -> requirement.startsWith(p) && !requirement.equals(p))
						&& !LogEntryHelper.specSectionLinks.containsValue(helper.getRequirementLink(requirement))) {
						offenders.add(source + ": " + requirement);
					}
				}
			}
		}
		assertThat(offenders)
			.as("Add a specSectionLinks entry in LogEntryHelper for each cited section, with the fragment from the "
				+ "page's table of contents; see 'CMF (Chile Open Finance)' in library/README.md")
			.isEmpty();
	}

	private static final Pattern STRING_LITERAL = Pattern.compile("\"([A-Za-z][^\"\\s]*-[^\"\\s]*)\"");

	// <section>-<item>.<sub-item>.<further> does not occur in the specs' text, but the xml2rfc v3
	// fragment of a nested list item does: #section-5.4.1-2.2.1 is paragraph 1 of item 2 of the
	// list in paragraph 2. Two components (e.g. 2.5) are ambiguous with a sub-item and not checked.
	private static final Pattern HTML_FRAGMENT_ITEM = Pattern.compile("^[^-]+-[0-9]+(\\.[0-9]+){2,}$");

	@Test
	public void requirementsCiteListItemsNotHtmlFragments() throws Exception {
		List<String> offenders = new ArrayList<>();
		try (Stream<Path> sources = Files.walk(Path.of("src", "main", "java"))) {
			for (Path source : sources.filter(p -> p.toString().endsWith(".java")).toList()) {
				Matcher literal = STRING_LITERAL.matcher(Files.readString(source));
				while (literal.find()) {
					String requirement = literal.group(1);
					String prefix = LogEntryHelper.specLinks.keySet().stream()
						.filter(requirement::startsWith)
						.reduce("", (a, b) -> b.length() > a.length() ? b : a);
					if (!prefix.isEmpty() && (requirement.contains(",")
						|| HTML_FRAGMENT_ITEM.matcher(requirement.substring(prefix.length())).matches())) {
						offenders.add(source + ": " + requirement);
					}
				}
			}
		}

		assertThat(offenders)
			.as("Cite requirements as <section>-<list item> as counted in the spec text, not as the "
				+ "spec's HTML fragment, and pass each as its own argument rather than joined with commas "
				+ "(see 'Requirement references' in AGENTS.md)")
			.isEmpty();
	}

	private static final Path SPEC_LIBRARY = Path.of("library", "specs");

	private static JsonObject specLibraryManifest() throws Exception {
		JsonObject manifest = JsonParser.parseString(Files.readString(SPEC_LIBRARY.resolve("manifest.json"), StandardCharsets.UTF_8))
			.getAsJsonObject();
		assertThat(manifest.getAsJsonObject("documents").entrySet())
			.as("library/specs/manifest.json must list at least one document")
			.isNotEmpty();
		return manifest;
	}

	@Test
	public void everySpecLinkIsAccountedForInTheSpecLibraryManifest() throws Exception {
		JsonObject manifest = specLibraryManifest();
		Map<String, String> linkUrlByPrefix = new HashMap<>();
		List<String> problems = new ArrayList<>();
		for (Map.Entry<String, JsonElement> doc : manifest.getAsJsonObject("documents").entrySet()) {
			String linkUrl = OIDFJSON.getStringOrNull(doc.getValue().getAsJsonObject().get("link_url"));
			if (linkUrl == null) {
				problems.add(doc.getKey() + ": document has no link_url in the manifest");
				linkUrl = "";
			}
			for (JsonElement prefix : doc.getValue().getAsJsonObject().getAsJsonArray("prefixes")) {
				if (linkUrlByPrefix.put(OIDFJSON.getString(prefix), linkUrl) != null) {
					problems.add(OIDFJSON.getString(prefix) + ": listed more than once in manifest");
				}
			}
		}
		for (String prefix : manifest.getAsJsonObject("excluded").keySet()) {
			if (linkUrlByPrefix.put(prefix, "") != null) {
				problems.add(prefix + ": listed more than once in manifest");
			}
		}
		for (Map.Entry<String, String> link : LogEntryHelper.specLinks.entrySet()) {
			String expected = linkUrlByPrefix.remove(link.getKey());
			String actual = link.getValue().split("#", 2)[0];
			if (expected == null) {
				problems.add(link.getKey() + ": not in library/specs/manifest.json");
			} else if (!expected.isEmpty() && !expected.equals(actual)) {
				problems.add(link.getKey() + ": LogEntryHelper links " + actual + " but the manifest has " + expected);
			}
		}
		linkUrlByPrefix.keySet().forEach(prefix -> problems.add(prefix + ": in manifest but not in LogEntryHelper"));

		assertThat(problems)
			.as("library/specs/manifest.json must list every LogEntryHelper.specLinks prefix; "
				+ "run scripts/spec_library.py seed, then sync --only <doc-id>; see 'Adding a specification' in library/README.md")
			.isEmpty();
	}

	/**
	 * The prefixes excluded from the manifest with a reason string instead of a library copy.
	 * Most have no copy anywhere; KSA-OF-1's PDF is under library/profiles/, and the sections cited
	 * as BCP195- are RFC 9325's, held under its own prefix. This list is closed: it only shrinks,
	 * as each text is imported.
	 */
	private static final Set<String> PREFIXES_WITHOUT_A_LIBRARY_COPY = Set.of(
		"BCP195-",
		"BrazilCIBA-", "BrazilOB-", "BrazilOB22-", "BrazilOBDCR-", "BrazilOPIN-",
		"CBUAE",
		"CDR-",
		"CID-CIBA-", "CID-IDA-", "CID-PURPOSE-", "CID-SP-",
		"FAPI-ISSUES-",
		"FAPI2-IMP-",
		"KSA", "KSA-OF-1",
		"OB-", "OBRW-", "OBSP-",
		"OID4VP-ID3-",
		"OpenID4VCI-",
		"PIDRULEBOOK-");

	@Test
	public void everySpecLinkHasItsTextInTheSpecLibrary() throws Exception {
		Set<String> withoutCopy = new TreeSet<>();
		List<String> problems = new ArrayList<>();
		for (Map.Entry<String, JsonElement> excluded : specLibraryManifest().getAsJsonObject("excluded").entrySet()) {
			JsonElement value = excluded.getValue();
			if (!value.isJsonObject()) {
				withoutCopy.add(excluded.getKey());
			} else {
				String dir = OIDFJSON.getStringOrNull(value.getAsJsonObject().get("private"));
				if (dir == null || dir.isBlank()) {
					problems.add(excluded.getKey() + ": excluded entry must be {\"private\": \"<directory in conformance-suite-private>\"}");
				}
			}
		}
		for (String prefix : withoutCopy) {
			if (!PREFIXES_WITHOUT_A_LIBRARY_COPY.contains(prefix)) {
				problems.add(prefix + ": excluded with a reason, so its text is in neither library");
			}
		}
		for (String prefix : new TreeSet<>(PREFIXES_WITHOUT_A_LIBRARY_COPY)) {
			if (!withoutCopy.contains(prefix)) {
				problems.add(prefix + ": no longer excluded with a reason; remove it from PREFIXES_WITHOUT_A_LIBRARY_COPY");
			}
		}

		assertThat(problems)
			.as("Every LogEntryHelper.specLinks prefix needs a copy of the text it cites in the spec library. Import it: "
				+ "under library/specs/ as a manifest document, or in conformance-suite-private/library/ with an "
				+ "excluded entry {\"private\": \"<dir>\"}. The prefixes with no copy are a closed list that only shrinks; "
				+ "see 'Every cited text is held in the library' in library/README.md")
			.isEmpty();
	}

	@Test
	public void specLibraryFilesMatchTheirManifestHashes() throws Exception {
		JsonObject documents = specLibraryManifest().getAsJsonObject("documents");
		List<String> problems = new ArrayList<>();
		for (Map.Entry<String, JsonElement> doc : documents.entrySet()) {
			boolean hasLinked = false;
			String linkedSha256 = null;
			for (JsonElement v : doc.getValue().getAsJsonObject().getAsJsonArray("versions")) {
				if ("linked".equals(OIDFJSON.getStringOrNull(v.getAsJsonObject().get("role")))) {
					linkedSha256 = OIDFJSON.getStringOrNull(v.getAsJsonObject().get("sha256"));
				}
			}
			for (JsonElement v : doc.getValue().getAsJsonObject().getAsJsonArray("versions")) {
				JsonObject version = v.getAsJsonObject();
				String role = OIDFJSON.getStringOrNull(version.get("role"));
				hasLinked |= "linked".equals(role);
				if ("translation".equals(role)
					&& (linkedSha256 == null || !linkedSha256.equals(OIDFJSON.getStringOrNull(version.get("translates_sha256"))))) {
					problems.add(doc.getKey() + ": the translation was made from an earlier text than the linked version; "
						+ "see 'Translations' in library/README.md");
				}
				String fileName = OIDFJSON.getStringOrNull(version.get("file"));
				if (fileName == null) {
					problems.add(doc.getKey() + ": version has no file in the manifest");
					continue;
				}
				Path file = SPEC_LIBRARY.resolve(fileName);
				if (!Files.isRegularFile(file)) {
					problems.add(doc.getKey() + ": " + file + " is missing");
					continue;
				}
				String expectedSha256 = OIDFJSON.getStringOrNull(version.get("sha256"));
				if (expectedSha256 == null) {
					problems.add(doc.getKey() + ": " + file + " has no sha256 in the manifest");
					continue;
				}
				if (!sha256(file).equals(expectedSha256)) {
					problems.add(doc.getKey() + ": " + file + " does not match the sha256 in the manifest");
				}
				if ("confluence".equals(OIDFJSON.getStringOrNull(version.get("source_format")))) {
					// The page as fetched and its diagrams, which the text shows only as "[image: ...]".
					String name = file.getFileName().toString().replaceFirst("(\\.[a-z]{2})?\\.txt$", "");
					Path source = file.resolveSibling("source").resolve(name);
					Map<String, String> sourceFiles = new TreeMap<>();
					sourceFiles.put("page.json", OIDFJSON.getStringOrNull(version.get("source_sha256")));
					if (version.has("source_images")) {
						for (Map.Entry<String, JsonElement> image : version.getAsJsonObject("source_images").entrySet()) {
							sourceFiles.put(image.getKey(), OIDFJSON.getString(image.getValue()));
						}
					}
					for (Map.Entry<String, String> sourceFile : sourceFiles.entrySet()) {
						Path path = source.resolve(sourceFile.getKey());
						if (!Files.isRegularFile(path) || !sha256(path).equals(sourceFile.getValue())) {
							problems.add(doc.getKey() + ": " + path + " is missing or does not match its sha256 in the manifest");
						}
					}
				}
			}
			if (!hasLinked) {
				problems.add(doc.getKey() + ": no version with role 'linked'");
			}
		}
		assertThat(problems).isEmpty();
	}

	private static String sha256(Path file) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
	}
}
