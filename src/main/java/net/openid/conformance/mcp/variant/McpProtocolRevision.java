package net.openid.conformance.mcp.variant;

import net.openid.conformance.variant.VariantParameter;

/**
 * The MCP protocol revision the test speaks. Revisions from 2026-07-28 onwards are "modern"
 * (stateless per-request `_meta`, `server/discover`); 2025-11-25 and earlier are "legacy"
 * (`initialize` handshake) - see basic/versioning#terminology.
 */
@VariantParameter(
	name = "mcp_protocol_revision",
	displayName = "MCP protocol revision",
	description = "The Model Context Protocol specification revision the implementation under test speaks. 2026-07-28 (the default) uses stateless per-request _meta; 2025-11-25 uses the initialize handshake and is offered so that clients whose SDK has not yet adopted 2026-07-28 can be exercised. Authorization is checked against the 2026-07-28 authorization specification under both revisions.",
	defaultValue = "2026-07-28",
	sortOrder = 10
)
public enum McpProtocolRevision {
	REV_2026_07_28("2026-07-28"),
	REV_2025_11_25("2025-11-25");

	private final String version;

	McpProtocolRevision(String version) {
		this.version = version;
	}

	/** The value sent on the wire in `MCP-Protocol-Version` and `_meta`. */
	public String version() {
		return version;
	}

	public boolean isModern() {
		return this == REV_2026_07_28;
	}

	@Override
	public String toString() {
		return version;
	}
}
