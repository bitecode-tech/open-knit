# Design

## Context

- Refresh tokens are rows in `auth.user_refresh_token`; the cookie value is the row `uuid`.
- All devices of a user share one active row (`JwtService.generateRefreshToken` reuses it).
- `JwtAuthFilter` accepts an access token when `JwtService.validateToken` returns true.

## Goals / Non-Goals

**Goals:** end other sessions on password change and reset; keep the change small and easy to copy.

**Non-Goals:** one token per device; revoking on logout; password setup without a current password for OAuth-only accounts; invalidating other unused reset codes.

## Decisions

1. **Session claim.** Access tokens carry `sid` = numeric id of the refresh token row. `validateToken` requires that row to be active. A token without `sid` is refused.
   - The row `uuid` is the refresh secret and must never enter a JWT: the access token is readable by scripts and appears in the OAuth redirect URL.
   - A second UUID column was rejected. A new `V2` migration in schema `auth` would sort below the `V1000` seed migration, so installations with `flyway.seed.data=true` would fail Flyway validation.
2. **Revoke and replace.** Change and reset revoke every active row of the user. Change then creates one new row with the latest revoked expiry, so "remember device" is neither extended nor shortened.
3. **Cookie, no new body.** `PUT /api/users/passwords` sets the refresh cookie and keeps an empty body. The browser then calls the existing refresh endpoint.
4. **One revocation method.** Admin revocation uses the same method and still answers 404 when nothing is active.
5. **Browser.** A response interceptor refreshes once and replays the request. A refused refresh (401 or 404) clears local state and notifies `AuthContext`; a network or server error does not. It does not call server logout, which could erase a cookie just replaced by another tab.
6. **User row lock.** A password login locks the user row before taking a refresh token and requires the hash it just checked to be unchanged. Password change locks the same row before revoking. Without this, a login with the old password that overlaps the change can receive the new row.
7. **401 for bad tokens.** `JwtAuthFilter` treats an expired or malformed bearer token as no authentication. Before, the exception escaped the filter and an idle browser never learned that its session had ended.

## Risks / Trade-offs

- One primary-key lookup per authenticated request. Accepted for immediate revocation.
- A request running in the same browser while the password changes can see 401 before the new cookie arrives. The change flow refreshes afterwards, which restores the session.
- The numeric row id is visible inside the signed token. No endpoint accepts it.
- An OAuth sign-in that overlaps a password change can receive the new row. It requires control of the provider account, not the old password.

## Existing installations

1. Deploy backend and frontend together. No migration, no new setting.
2. Access tokens issued earlier are refused once. The new browser code refreshes them; an already open old page needs a reload.
3. Earlier password changes revoked nothing. If theft is suspected, run `UPDATE auth.user_refresh_token SET revoked = TRUE WHERE revoked = FALSE;` (everyone logs in again).
4. Custom code calling `generateAccessToken` must pass the refresh token.
5. Non-browser clients of `PUT /api/users/passwords` must use the returned cookie.

## Porting

Copy the changes to the files listed in the proposal's Impact section. They depend only on the existing `identity` module and `_common`.
