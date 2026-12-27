# Decisions

User answers (2026-12-27):

- Use OpenSpec. Do everything recommended: plan, implement, deliver.
- The application is a template and is not deployed anywhere.
- Revoke access tokens at once, at the cost of one lookup per request.

Made during planning:

- `sid` holds the row id, not the refresh token UUID. The chat proposal said "refresh token ID"; using the UUID would have leaked the refresh secret.
- Access tokens without `sid` are refused instead of being honoured until expiry. Simpler, and nothing is deployed.
- The broken settings-page password form is fixed here: endpoint, wrong-password message, mandatory confirmation.

Change size: medium. Test scope: identity integration tests, frontend unit test for the interceptor, typecheck and lint, one throwaway headless browser check.
