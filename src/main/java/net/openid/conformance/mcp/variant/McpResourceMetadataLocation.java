package net.openid.conformance.mcp.variant;

import net.openid.conformance.variant.VariantParameter;

/**
 * Where the suite, acting as the MCP server, publishes its Protected Resource Metadata
 * (basic/authorization/authorization-server-discovery#protected-resource-metadata-discovery-requirements).
 */
@VariantParameter(
	name = "mcp_resource_metadata_location",
	displayName = "Protected resource metadata location",
	description = "Whether the suite's MCP server serves RFC 9728 metadata at the well-known path (and also names it in WWW-Authenticate), or only at a non-well-known path that is named solely in the WWW-Authenticate resource_metadata parameter.",
	defaultValue = "well_known",
	sortOrder = 30
)
public enum McpResourceMetadataLocation {
	WELL_KNOWN,
	RESOURCE_METADATA_ONLY;

	@Override
	public String toString() {
		return name().toLowerCase();
	}
}
