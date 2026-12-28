# The CurseForge id out of the public release logs (R-45)

## Cause

`release.yml` gave the CurseForge project id to the shared `publish-mod.yml` as an input, read from a repository variable. A run's log prints its inputs, and this repository's logs are public. GitHub masks a secret.

## Done

- `release.yml` passes the id under `secrets:`, from the secret `CURSEFORGE_ID` (set on 2026-12-27), and no longer as an input. The shared workflow takes it since ci-workflows PR #18, under `@v1`.
- The release skill names the secret, and its checks after a release read the masked id and the CurseForge upload in the log.

The Modrinth id stays a variable. The logs of the releases up to 1.4.0 keep the CurseForge id.

## Verified

- `actionlint` on the workflows: no error.
- The same path in another repository: Wildcrest Companion's release v0.3.4 (2026-12-27, run 52187191651) gives its id to `publish-mod.yml@v1` as this secret. Its Publish job logs `curseforge-id: ***`, then `Successfully published assets to CurseForge`.

## Not verified

- Farfield's own release: only a pushed tag runs it. To read in the log of 1.5.0: one `curseforge-id: ***` line in each Publish job (the other `curseforge-id:` lines, the unused input, are empty), and CurseForge named in each `Successfully published` line. A missing or empty secret would skip CurseForge with the run still green; `gh secret list` shows it exists, its value cannot be read back.
- The repository variable `CURSEFORGE_ID` is no longer read. It can be deleted once that release has gone through.
