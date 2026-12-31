---
name: farfield-project-docs-format
description: Use when writing Farfield ADRs, journals or STATUS.md prose.
category: workflow
---

# Farfield project docs: no hard wrap

Write every Markdown file of the project (`CLAUDE.md`, `README.md`, `docs/adr/`, `docs/journal/`, `docs/STATUS.md`, `docs/plans/`, the analyses and the other docs) with one line per paragraph and per list item. Never hard-wrap at a fixed width (ADR-185).

- Why: a wrap at a fixed width makes a one-word change touch every line after it, and GitHub and editors fold long lines anyway. The user, 2026-12-02, asked why lines should be cut at all.
- The decisions up to ADR-184 were written wrapped at about 78 characters. They were unwrapped on 2026-12-02 by a script, format only: do not take an old commit's wrapped text as the model.
- Reformatting a decision is not rewriting it (the user, translated: "we do not rewrite the ADRs, we format them"). Changing its words still is: a new decision amends or supersedes it.
- Before committing a doc you wrote, check that no text line follows another text line without a blank line between them, outside tables and code blocks.
- A format-only change is proven, not asserted: the Markdown must render to the same HTML before and after, with the same words in the same order.
- Only the archived daily logs of `docs/progress/` keep the wrap they were written with: never add to them, and do not reformat them unless the user asks.
- When the user asks to reformat some files, name the other files written the same way and offer to include them, instead of leaving them out without asking. On 2026-12-02 the plans and `CLAUDE.md` were left wrapped after the ADRs were unwrapped; the user asked why they had been left out.
- Everything in git is in English, quotations of the user included: translate or paraphrase them. The user's French words stay in the conversation, never in an ADR or a journal.
- When a decision amends an older one, the new ADR's Status line names the numbers it amends, and the older line in `docs/adr/README.md` reads `active, amended by NNN`. A new ADR that amends a decision whose index line still says plain `active` is a defect the review must catch.
- A journal sentence about what is persisted or what a store holds (keys, ids, files) is a claim about the code: read the writer (`KeyFile`, the store's save callbacks) before writing it. In the dead-code journal of 2026-12-31 the sentence "stores hold the keys, the registry lives in memory only" was wrong, and the review found it.
