# identity/session-revocation Specification

## Purpose
Defines when a user's sessions end, so that changing or resetting a password locks out anyone holding a stolen token.

## Requirements

### Requirement: Password change ends other sessions

After a successful password change the system SHALL refuse every refresh token and access token issued to that user before the change, and SHALL give the changing session a new refresh token with the same expiry.

#### Scenario: Old tokens are refused

- **WHEN** a user changes the password
- **THEN** a refresh or an authenticated request with an earlier token of that user is answered with 401

#### Scenario: Current session stays logged in

- **WHEN** a user changes the password
- **THEN** the response sets a new refresh cookie that yields a working access token

#### Scenario: Failed change

- **WHEN** the current password is wrong
- **THEN** the request is refused and all existing tokens keep working

#### Scenario: Login overlapping the change

- **WHEN** a login with the old password is still in progress while the password changes
- **THEN** it is refused

#### Scenario: Other users

- **WHEN** a user changes the password
- **THEN** sessions of other users keep working

### Requirement: Password reset ends all sessions

After a forgotten-password reset the system SHALL refuse every earlier refresh token and access token of that user.

#### Scenario: Reset

- **WHEN** a password is reset with a valid code
- **THEN** earlier tokens are answered with 401 and login with the new password works

### Requirement: Access follows the refresh token

The system SHALL accept an access token only while the refresh token it was issued for is neither revoked nor expired. The access token MUST NOT contain the refresh token value.

#### Scenario: Admin revocation

- **WHEN** an administrator revokes a user's refresh token
- **THEN** that user's access token is answered with 401

#### Scenario: Expired token

- **WHEN** an access token has expired or cannot be verified
- **THEN** a protected request is answered with 401

#### Scenario: Token without a session

- **WHEN** a correctly signed access token names no session
- **THEN** it is answered with 401

### Requirement: Browser follows revocation

The browser application SHALL try one token refresh after a 401 and SHALL show the user as logged out when the refresh is refused. A temporary failure MUST NOT log the user out.

#### Scenario: Revoked session

- **WHEN** another device changes the password and this browser makes its next request
- **THEN** this browser returns to the login page
