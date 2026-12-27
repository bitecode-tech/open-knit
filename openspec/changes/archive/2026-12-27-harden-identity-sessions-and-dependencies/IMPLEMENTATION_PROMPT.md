# Implement: harden identity sessions and dependencies

Workspace: `/home/hubert/IdeaProjects/open-knit/.workspaces/identity-open-items`
Branch: `fix/identity-open-items`, base `origin/main` `bd75074`.

Read first, in this change directory: `tasks.md`, `DECISIONS.md`, `design.md`, `specs/`. Then `AGENTS.md`, `backend/AGENTS.md`, `frontend/AGENTS.md`, `backend/modules/identity/AGENTS.md`.

Rules: do not deploy; do not edit biteinvoice; do not print secrets; browser checks use headless Playwright only.

Orchestrate: dispatch backend, tests, frontend, frontend dependencies and scaffolder dependencies in parallel with owned paths. Subagents edit only. Then run the checks in `tasks.md` section 4 once, send failures back, and run a reviewer pass.

Deliver: archive the change, commit, open a pull request, merge to `main`, verify the remote SHA, check open Dependabot alerts, remove the worktree and branch.
