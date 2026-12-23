package net.openid.conformance.frontchannel;

import org.htmlunit.BrowserVersion;
import org.htmlunit.MockWebConnection;
import org.htmlunit.Page;
import org.htmlunit.WebClient;
import org.htmlunit.WebWindow;
import org.htmlunit.html.HtmlPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.net.URI;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BrowserControl relies on HtmlUnit itself refusing to let a page served over http load a file from
 * the machine the suite runs on. This pins that behavior of the HtmlUnit version in use, on a
 * WebClient without any of BrowserControl's own restrictions.
 */
public class HtmlUnitLocalFileAccess_UnitTest {

	private static final String FILE_CONTENT = "local-file-content-5d2a9e";
	private static final String PAGE_URL = "http://localhost/page";
	private static final String STARTED_URL = "http://localhost/started";

	@TempDir
	Path tempDir;

	private String htmlFileUrl;
	private String javaScriptFileUrl;

	@BeforeEach
	public void setUp() throws Exception {
		Path html = tempDir.resolve("local.html");
		Files.writeString(html, "<html><body>" + FILE_CONTENT + "</body></html>");
		htmlFileUrl = html.toUri().toString();

		Path javaScript = tempDir.resolve("local.js");
		Files.writeString(javaScript, "document.body.setAttribute('data-loaded', '" + FILE_CONTENT + "');");
		javaScriptFileUrl = javaScript.toUri().toString();
	}

	@ParameterizedTest
	@EnumSource(LocalFileLoadMechanism.class)
	public void pageServedOverHttpCannotLoadLocalFile(LocalFileLoadMechanism mechanism) throws Exception {
		assertThat(localFileIsLoaded(mechanism, false)).isFalse();
	}

	/**
	 * Shows that each page really does ask for the file: it is loaded once HtmlUnit is told to allow
	 * it. An XMLHttpRequest from an http page to a file is refused whatever the options say.
	 */
	@ParameterizedTest
	@EnumSource(value = LocalFileLoadMechanism.class, mode = EnumSource.Mode.EXCLUDE, names = "XML_HTTP_REQUEST")
	public void localFileIsLoadedWhenAccessIsAllowed(LocalFileLoadMechanism mechanism) throws Exception {
		assertThat(localFileIsLoaded(mechanism, true)).isTrue();
	}

	private boolean localFileIsLoaded(LocalFileLoadMechanism mechanism, boolean localFileAccessAllowed) throws Exception {
		try (WebClient client = new WebClient(BrowserVersion.CHROME)) {
			client.getOptions().setThrowExceptionOnScriptError(false);
			client.getOptions().setLocalFileAccessFromRemotePagesAllowed(localFileAccessAllowed);

			URL pageUrl = URI.create(PAGE_URL).toURL();
			String fileUrl = mechanism.loadsJavaScript() ? javaScriptFileUrl : htmlFileUrl;
			MockWebConnection connection = new MockWebConnection();
			connection.setDefaultResponse("");
			connection.setResponse(pageUrl, mechanism.pageLoading(fileUrl, STARTED_URL));
			client.setWebConnection(connection);

			client.getPage(pageUrl);
			client.waitForBackgroundJavaScript(2000);

			assertThat(connection.getRequestedUrls()).extracting(URL::toString).contains(STARTED_URL);

			for (WebWindow window : client.getWebWindows()) {
				Page page = window.getEnclosedPage();
				if (page == null) {
					continue;
				}
				if (page.getWebResponse().getContentAsString().contains(FILE_CONTENT)) {
					return true;
				}
				if (page instanceof HtmlPage htmlPage && htmlPage.asXml().contains(FILE_CONTENT)) {
					return true;
				}
			}
			return false;
		}
	}
}
