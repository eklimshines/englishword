---
description: Get a second-opinion code review from Codex CLI
argument-hint: "[--uncommitted | --base <branch> | --commit <sha>] [instructions]"
allowed-tools: Bash(codex review:*)
---

Run `codex review $ARGUMENTS` (default to `--uncommitted` if no target flag is given; if there are no uncommitted changes, use `--commit HEAD`). Use a 10-minute timeout.

Then show Codex's findings to the user. For each one, check it against the code and say whether you agree, disagree (and why), or are unsure. Do not apply fixes unless asked.
