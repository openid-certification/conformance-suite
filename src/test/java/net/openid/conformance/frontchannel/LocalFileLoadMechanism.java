package net.openid.conformance.frontchannel;

/**
 * The ways a page served over http can ask a browser to load another URL. Each builds the markup
 * of a page that loads the given target without any user interaction.
 */
enum LocalFileLoadMechanism {

	IFRAME(false, "<iframe src=\"%s\"></iframe>"),

	SCRIPT_SRC(true, "<script src=\"%s\"></script>"),

	XML_HTTP_REQUEST(false, """
		<script>
		var request = new XMLHttpRequest();
		request.open('GET', '%s', false);
		request.send();
		document.body.appendChild(document.createTextNode(request.responseText));
		</script>"""),

	LOCATION_HREF(false, "<script>window.location.href = '%s';</script>"),

	WINDOW_OPEN(false, "<script>window.open('%s');</script>"),

	FORM_SUBMIT(false, """
		<form id="form" method="post" action="%s"></form>
		<script>document.getElementById('form').submit();</script>"""),

	META_REFRESH(false, "<meta http-equiv=\"refresh\" content=\"0;url=%s\">");

	private final boolean loadsJavaScript;
	private final String markup;

	LocalFileLoadMechanism(boolean loadsJavaScript, String markup) {
		this.loadsJavaScript = loadsJavaScript;
		this.markup = markup;
	}

	/**
	 * Whether the target is executed as a script; otherwise it is loaded as a document.
	 */
	boolean loadsJavaScript() {
		return loadsJavaScript;
	}

	/**
	 * A page that first requests startedUrl, to show that its scripts run, and then loads targetUrl.
	 */
	String pageLoading(String targetUrl, String startedUrl) {
		return """
			<html><body>
			<script>
			var started = new XMLHttpRequest();
			started.open('GET', '%s', false);
			started.send();
			</script>
			%s
			</body></html>
			""".formatted(startedUrl, markup.formatted(targetUrl));
	}
}
