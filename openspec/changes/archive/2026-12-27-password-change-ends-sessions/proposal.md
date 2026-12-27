# Proposal

## Why

Changing or resetting a password does not end any session in open-knit. Confirmed by reading `origin/main` `1687e8c`:

- `UserService.changePassword` and `resetForgottenPassword` only store the new hash.
- Refresh tokens stay valid for 7 days, or 365 days with "remember device". OAuth logins issue the same tokens.
- Access tokens are stateless and stay valid until expiry (15 minutes by default).
- The settings page cannot change the password at all: `UserClient.changePassword` posts to the reset endpoint.

A stolen session therefore survives the one action a user takes to stop it.

## What Changes

- A password change or reset revokes all refresh tokens of the user.
- **BREAKING** Access tokens are bound to their refresh token and stop working the moment it is revoked. Access tokens issued before this change are refused.
- `PUT /api/users/passwords` sets a new refresh cookie so the session that changed the password stays logged in.
- Admin token revocation also cuts access tokens at once.
- The settings page calls the correct endpoint, shows a wrong-current-password error, and requires matching confirmation.
- The browser refreshes once on 401 and returns to the login page when the session is gone.

## Capabilities

### New Capabilities

- `identity/session-revocation`: when sessions of a user end, and what the current session keeps.

### Modified Capabilities

None. The repository has no specs yet.

## Impact

- Backend `identity`: `JwtService`, `RefreshTokenRepository`, `AuthService`, `OAuth2ProvidersService`, `UserService`, `UserController`, `AdminAuthService`.
- Backend test support: `_common` `TestDataFactory`, `Paths`.
- Frontend `identity`: `AuthService`, `AuthContext`, `UserClient`, `UserService`, `UpdateUserPasswordSection`, `ChangePasswordState`.
- No database migration, no configuration change, no new dependency.
