![OIDF logo](https://gitlab.com/openid/conformance-suite/-/raw/master/src/main/resources/static/images/openid.png?ref_type=heads)

This is the OpenID Foundation conformance suite, which covers OpenID Connect,
FAPI1-Advanced, FAPI2, FAPI-CIBA and OpenID for Identity Assurance (ekyc).

The project is located at https://gitlab.com/openid/conformance-suite
and all issues / merge requests should be submitted there.

See the wiki for more info: https://gitlab.com/openid/conformance-suite/wikis/home

For user instructions for testing / certifying please see:

https://openid.net/certification/instructions/

To get started as a developer or running the conformance suite locally, see:

https://gitlab.com/openid/conformance-suite/wikis/Developers/Build-&-Run

For guidelines for submitting contributions, see:

https://gitlab.com/openid/conformance-suite/wikis/Developers/Contributing

### Coding agents

`AGENTS.md` is the canonical project guidance. Claude Code imports it through
`CLAUDE.md`; Codex reads it directly. The tracked `.codex/config.toml` raises
Codex's instruction budget for nested guidance and applies in trusted checkouts.

The shared `openid-review` skill lives in `.agents/skills/openid-review/`.
Claude Code discovers it via the relative directory symlink at
`.claude/skills/openid-review`. Edit only the canonical skill. From a new checkout,
start a fresh session in the repository root:

- Codex: list skills with `/skills` and invoke `$openid-review origin/master`.
- Claude Code: invoke `/openid-review origin/master`.

For nested working directories, also verify that the root and local guidance
are loaded and the review skill is available exactly once. Use a disposable
branch with a documentation-only change for the smoke test; compare the review
scope and severity grouping, not identical wording from the two models.

On Windows, Git must materialize directory symlinks (`core.symlinks=true` and
appropriate OS permissions, or a WSL checkout). If the link is a plain text
file instead of a directory link, Claude will not discover the shared skill.

Keep Claude-specific plugins in `.claude/settings.json` and Codex-specific
settings in `.codex/config.toml`; they are not interchangeable. Use each
agent's own local configuration for personal settings. Other coding agents
are not yet verified against this repository's layout.

OpenID Foundation would like to thank the follow people/organisations:

* OpenBanking Ltd, for donating the FAPI conformance suite that formed
the basis of this code

* Office of the National Coordinator for Health Information
Technology, for donating the prototype code that formed the basis of
the FAPI conformance suite and some further enhancements.

* Authlete, for providing ongoing access to test environments compliant with
OpenID Connect, FAPI-R, FAPI-RW, FAPI1, FAPI2, FAPI-CIBA, PAR and DPoP specifications.

* Authlete, for various contributions of code including additional
PAR and FAPI tests

* Kumar Jayanti, for contributing the initial PAR versions of the FAPI-RW tests
