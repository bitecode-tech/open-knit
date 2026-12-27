## Why

The session-revocation change left older gaps open. Logout only deletes the cookie. An account without a password can set one without proof of identity. Unused reset codes stay valid after the password changes. GitHub also reports 262 npm dependency alerts.

## What Changes

- Every login gets its own refresh token. Logout revokes that token.
- `PUT /api/users/passwords` refuses (403) an account that has no password. Such accounts set one through the emailed reset link.
- A missing current or new password answers 400, not 500.
- A reset code stops working once the password changes.
- npm dependencies of `frontend`, `scaffolder` and `scaffolder/ui` move to patched versions, including zod 4.

## Capabilities

### New Capabilities

- `identity/account-recovery`: how a password is first set and recovered.

### Modified Capabilities

- `identity/session-revocation`: one session per login, and logout revokes it.

## Impact

- Backend: identity module (`auth`, `user`).
- Frontend: password settings; dependency manifests and lockfiles; zod schemas.
- Scaffolder: dependency manifests and lockfiles; code that uses upgraded APIs.
- No database migration.
