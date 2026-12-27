## Context

`auth.user_refresh_token` holds one active row per user, shared by all devices. Access tokens carry `sid`, the row id. Password change revokes the row and creates a new one.

## Goals / Non-Goals

**Goals:** close the listed gaps; no database migration; no known npm alert with an available fix.

**Non-Goals:** session list UI; cleanup of expired rows; OAuth sign-in serialized with password change; changes in biteinvoice.

## Decisions

1. **One row per login.** `generateRefreshToken` always creates a row. The schema already allows many rows per user.
2. **Logout.** `POST /api/oauth/logout` revokes the row named by the cookie. A missing or unreadable cookie still answers 200.
3. **Password change.** It revokes all rows and creates one new row with the expiry of the changing session, found by the `sid` of the request. A short session must not inherit another device's long expiry.
4. **No password, no direct set.** `PUT /passwords` answers 403. The settings page offers to email the reset link, which proves mailbox control. A re-sign-in with the provider was rejected: more code, and no help for invited accounts.
5. **Reset codes.** The cached code data holds the password hash at issue time. Reset locks the user row and refuses the code (404) if the hash differs. No per-user code index is needed.
6. **Dependencies.** Upgrade direct dependencies; use pnpm overrides only where no parent release pulls the patched version.

## Risks / Trade-offs

- More refresh-token rows. Accepted; expired rows were never removed before either.
- A passwordless user is signed out by the reset and must log in with the new password or the provider.
- zod 4 is a major upgrade. Typecheck, tests, build and a browser check cover it.

## Existing installations

Existing shared rows stay valid. Devices that share one stay linked until one logs out, which then logs out all of them once.
