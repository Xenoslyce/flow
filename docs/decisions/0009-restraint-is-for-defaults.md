# Restraint applies to defaults, never to modes

**Decision.** The restrained design contract decides what a fresh install looks like for PRESENTATION and PLAYER-ONLY settings. It never forces a mode and never overrides a value the user stored.

**Rejected.** Shipping restraint as a profile that writes values; making expressive options harder to reach.

**Why.** The profile in 0001 treated the Home layout as an appearance choice and overwrote it. Modes are how the user organises the app, not how it looks.

**Revisit when.** None for stored values. Defaults can be revisited per setting with a before and after capture.
