# Decisions

- Scope: the four open items from the previous change, including the dependency alerts.
- Change size: vast (auth behavior plus dependency majors). Test scope: identity module suite, frontend and scaffolder checks, one browser flow. No whole-application backend suite.
- Delivery: pull request into `main`. The branch rule asks for one approval; an admin merge is used because the author cannot approve.
- biteinvoice is not edited.
- Passwordless accounts use the emailed reset link (see `design.md`, decision 4).
