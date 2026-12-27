# identity/account-recovery Specification

## Purpose
How a user sets or resets a password through the emailed link, and which input and timing cases are refused.

## Requirements

### Requirement: First password needs mailbox proof

The system MUST NOT set a password on an account without one through the authenticated password-change endpoint.

#### Scenario: Direct set refused

- **WHEN** a user without a password calls the password-change endpoint
- **THEN** it is answered with 403 and the account still has no password

#### Scenario: Set through email

- **WHEN** that user completes the emailed reset link
- **THEN** login with the new password works

#### Scenario: Settings page

- **WHEN** a user without a password opens the password settings
- **THEN** the page offers to email the link instead of showing the password form

### Requirement: Reset codes die with the password

A reset code SHALL work only while the password is the one that existed when the code was issued.

#### Scenario: Password changed after the code was sent

- **WHEN** the password is changed or reset and an earlier code is used
- **THEN** the code is refused and the password stays unchanged

### Requirement: Invalid password input is a client error

The system SHALL answer 400 to a new password over 72 UTF-8 bytes and to a reset without a code.

#### Scenario: Password too long

- **WHEN** a password change or reset sends a new password over 72 UTF-8 bytes
- **THEN** it is answered with 400 and the old password still works

#### Scenario: Missing reset code

- **WHEN** a reset is sent without a verification code
- **THEN** it is answered with 400

### Requirement: A reset is not undone by a concurrent profile write

A stale write of the same user that started before a password reset MUST NOT restore the old password.

#### Scenario: MFA change overlaps a reset

- **WHEN** a request loaded the user before a reset and writes it after
- **THEN** that write is refused and only the new password works
