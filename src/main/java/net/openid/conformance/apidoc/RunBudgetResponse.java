package net.openid.conformance.apidoc;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "How much of each limit on creating test modules the current user has used")
public record RunBudgetResponse(
	@Schema(description = "One entry per limit that applies to the user; empty when the server has no limit for them") List<Window> windows,
	@Schema(description = "Tag of the published docker image that matches this server") String imageTag,
	@Schema(description = "Where running your own copy of the conformance suite is documented") String selfHostingUrl) {

	@Schema(name = "RunBudgetWindow", description = "A limit on the test modules created within a rolling window")
	public record Window(
		@Schema(description = "Length of the window in hours") long hours,
		@Schema(description = "How many test modules the user may create within the window") long limit,
		@Schema(description = "How many the user has created within the window") long used) {
	}
}
