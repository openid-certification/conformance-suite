/**
 * Mock token data matching the /api/token response shape.
 * GET /api/token returns an array of { _id, expires } objects.
 * POST /api/token returns { token: "generated-value" }.
 */

const DAY_MS = 86400000;

export const MOCK_TOKENS = [
  {
    _id: "token-abc-123-def-456",
    expires: Date.now() + 30 * DAY_MS,
  },
  {
    _id: "token-ghi-789-jkl-012",
    expires: Date.now() + 7 * DAY_MS,
  },
  {
    _id: "token-permanent-001",
    expires: null,
  },
];

export const MOCK_CREATED_TOKEN = {
  token: "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ0ZXN0dXNlckBleGFtcGxlLmNvbSJ9.mock-signature-value",
};

/**
 * GET /api/runner/budget on a server that limits how many test modules a user
 * can create. A server without limits returns an empty `windows` array.
 */
export const MOCK_RUN_BUDGET = {
  windows: [
    { hours: 1, limit: 1000, used: 12 },
    { hours: 168, limit: 5000, used: 1312 },
  ],
  retryAfterSeconds: null,
  imageTag: "release-v5.3.7",
  selfHostingUrl: "https://gitlab.com/openid/conformance-suite/-/wikis/Developers/Build-&-Run",
};
