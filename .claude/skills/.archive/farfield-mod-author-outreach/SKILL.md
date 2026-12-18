---
name: farfield-mod-author-outreach
description: Use when messaging a mod author: issue, PR or Discord.
category: minecraft-modding
---

# Write to another mod's author about a Farfield compatibility gap

Before any message, check the other mod's licence, its author's activity and every rule the author has stated anywhere, then pick the channel. A pull request goes only where the licence allows outside changes and the author takes them; otherwise send an issue or message that asks first.

1. Channel by licence:
   - All Rights Reserved, closed source (Create: Sky): a message only, no pull request, no change to its jar. Use the contact linked on its CurseForge page.
   - Open licence and an author who takes outside changes: a pull request from a fork, on the branch the author still maintains.
   - Licence or author asks for written permission first (Cirrus): an issue asking whether a pull request is welcome. No code goes in before a written yes.
2. The author's stated rules, across all their repositories: list every comment they wrote (`gh search issues --commenter <author> --limit 100`, then read each thread with its newest comments first), not only the issues of the target repository. A rule may sit in a closed issue of another of their mods and nowhere in a README, CONTRIBUTING file or store page. Barometry's author had welcomed pull requests on its repository, then wrote "will not be accepting non-human written code" in a Mydriasis issue a month before our PR, and refused it as "slop". When an author refuses AI-written code, send no code: at most an issue that describes the gap, and only if the user wants it.
3. Activity: read the date of the repository's last commit. An author away for months rarely answers a bare report; a finished pull request gets an answer. Give the details for the other versions in its text.
4. Public sources only: say what was read from the author's page, the release or the public docs, and never quote the other mod's code. State that every test used a private test mod, with the other mod's jar untouched and nothing published.
5. Re-check before quoting: run the claim on the author's latest file first. A claim true on an old version may not hold on the next (Create: Sky 0.1.0 "clouds stop before the horizon" was not seen on 0.1.2).
6. The user posts to GitHub and Discord himself. The assistant cannot read a Discord link, so ask the user for the author's reply.

Compatibility facts and test recipes: `farfield-mod-compat-bridges`.