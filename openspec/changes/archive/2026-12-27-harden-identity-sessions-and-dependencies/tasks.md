## 1. Backend identity

- [x] 1.1 One refresh token per login; logout revokes it; password change keeps the current session's expiry
- [x] 1.2 403 for passwordless password change; 400 for missing passwords
- [x] 1.3 Reset codes bound to the password hash at issue time
- [x] 1.4 Integration tests for the new scenarios; identity `AGENTS.md`

## 2. Frontend identity

- [x] 2.1 Password settings offer the emailed link to passwordless accounts

## 3. Dependencies

- [x] 3.1 `frontend`: patched versions, zod 4 migration
- [x] 3.2 `scaffolder` and `scaffolder/ui`: patched versions

## 4. Verification

- [x] 4.1 `./gradlew :modules:identity:test :modules:identity:integrationTest`
- [x] 4.2 `frontend`: typecheck, tests, build, lint of changed files, `pnpm audit`
- [x] 4.3 `scaffolder` and `scaffolder/ui`: build, typecheck, tests, `pnpm audit`
- [x] 4.4 Headless Playwright: login, logout, second device, password change
- [x] 4.5 Review of the diff
