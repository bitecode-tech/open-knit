# Tasks

## 1. Backend

- [x] 1.1 Bind access tokens to refresh token rows (`sid`) and check the row in `validateToken`
- [x] 1.2 Revoke all active rows on password change and reset; replace the row and set the cookie on change
- [x] 1.3 Use the same revocation for the admin endpoint
- [x] 1.4 Update the identity `AGENTS.md`

## 2. Backend tests

- [x] 2.1 Update `TestDataFactory`; cover change, reset, wrong password, admin revoke, token without `sid`, no refresh secret in the access token

## 3. Frontend

- [x] 3.1 Fix the password change endpoint, error message and confirmation
- [x] 3.2 Refresh once on 401 and end the session when that fails; add a unit test
- [x] 3.3 Update the identity frontend `AGENTS.md` if it exists

## 4. Verification

- [x] 4.1 `./gradlew :modules:identity:integrationTest` and `:modules:identity:test`
- [x] 4.2 `pnpm typecheck`, `pnpm lint` on changed files, `pnpm test`
- [x] 4.3 Headless browser check: change the password in one session, see the other one logged out
- [x] 4.4 Reviewer pass
