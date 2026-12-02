# ADR-182 — Skill evidence files stay local

Status: accepted, 2026-12-01. Amends ADR-042, where the project skills
were tracked with everything autoharness writes beside them but its
counters.

- **Context**: autoharness writes, for each change it makes to a skill, a
  `references/evidence-<hash>.md` file: the slice of the session that
  justified the change, kept as it was said. 431 of them were tracked.
  Each skill commit needed a manual pass over them, since a slice can
  quote another mod's code, a player's comment or the user's own messages,
  and the repository is public: on 2026-11-30 three were left out of a
  commit for that reason, with nowhere to go. Only the ledger
  (`.ledger.jsonl`) points at these files, no `SKILL.md` does, and the
  ledger is already local (ADR-042): on another machine they are orphans.
  The user's own setup repository already ignores them. The user:
  "je me demande s'il ne faudrait pas ne plus les envoyer sur github".
- **Decision**: `.gitignore` takes `.claude/skills/**/references/evidence-*.md`,
  and the 431 files leave the index (`git rm --cached`): they stay on the
  disk, where autoharness reads them. What is tracked of a skill is what a
  reader uses: `SKILL.md`, the references written by hand, scripts and
  templates. Why a skill changed is read in its diff and its commit.
- **History is not rewritten**: a scan of the 431 files found the Windows
  user folder's path in 19 of them (the same name as the code's package)
  and one method signature read from another mod's jar; no e-mail
  address, host name, network address or secret. They stay in the past
  commits.
