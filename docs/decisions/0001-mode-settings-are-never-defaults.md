# MODE settings are never part of a defaults profile

**Decision.** Defaults work (a profile, a reset, a first-run pass) may change the default of a PRESENTATION or PLAYER-ONLY setting. It never writes a stored value and never touches a MODE setting such as Home Display Mode or cards per row.

**Rejected.** A restrained profile that writes every appearance value on first launch; a reset row that restores all settings at once; changing defaults by migrating stored values.

**Why.** An appearance profile built on the freebuff branch wrote browsing-mode values on launch and offered Reset to restrained defaults. It reverted Home Display Mode to the grid (ground truth 1.10) and broke the Home feed. It was deleted before it was committed, but APKs built from it had already been shared.

**Revisit when.** A per-setting classification test exists, every MODE setting is covered by it, and a user asks for a one-tap reset that is scoped to PRESENTATION only.
