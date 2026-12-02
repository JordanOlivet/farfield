# ADR-106 — An agent's dev client out of the way is silent

Status: accepted, 2026-10-30. Amends ADR-096.

- **Context**: the user heard the minimized dev clients the agent ran:
  "le son du jeu est activé. Il faudra le désactivé par défaut".
- **Decision**: with `-PagentWindow=minimized|background`, the agent
  client sets the sound listener's gain to 0 every tick
  (`SoundManager.updateSourceVolume(MASTER, 0)`), not the master option:
  the run dir's `options.txt` keeps the user's volume for their own runs.
  One `Agent window: sound muted` log line.
- **Result**: a NeoForge dev run logged the line 6 s after launch;
  `soundCategory_master:1.0` unchanged. Not heard (the agent has no ears).
