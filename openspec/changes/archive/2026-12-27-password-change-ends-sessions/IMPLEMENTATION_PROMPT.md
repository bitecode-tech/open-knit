# Implementation prompt: a password change ends every other login

## Workspace

`/home/hubert/IdeaProjects/open-knit/.workspaces/password-change-sessions`, branch `fix/password-change-revokes-sessions`, based on `origin/main` `1687e8c`. If it is gone, create a new worktree under `.workspaces/` from freshly fetched `origin/main`.

## Read first

In `openspec/changes/password-change-ends-sessions/`: `tasks.md`, `DECISIONS.md`, `design.md`, `specs/identity/session-revocation/spec.md`. Then `AGENTS.md`, `backend/AGENTS.md`, `frontend/AGENTS.md`, `backend/modules/identity/AGENTS.md`.

## Hard rules

- Revoke at once. Never put the refresh token UUID into a JWT.
- No database migration.
- Do not touch other worktrees or the untracked folders in the primary checkout. Do not edit biteinvoice.
- Do not deploy or push to a production branch. Never print secret values.

## Orchestration

Dispatch three packages in parallel. Subagents edit only; the orchestrator runs all checks.

1. Backend main code and identity `AGENTS.md` (tasks 1.x), owns `backend/modules/identity/src/main`.
2. Backend tests (task 2.1), owns `backend/modules/identity/src/test` and `backend/modules/_common/src/test`.
3. Frontend (tasks 3.x), owns `frontend/modules/identity`.

Contract for 1 and 2: `generateAccessToken(User, RefreshToken)`; `generateRefreshToken(User, boolean)` unchanged; `revokeRefreshTokens(String username)` returns the revoked rows; `replaceRefreshTokens(User)` returns the new row; `UserService.changePassword` returns that row.

Then run tasks 4.x once, review each diff, and run a reviewer pass.

## Delivery

Commit only task files, push to `main`, verify the remote SHA contains the commit, fast-forward the primary `main` if it has no tracked changes, then remove this worktree and branch.
