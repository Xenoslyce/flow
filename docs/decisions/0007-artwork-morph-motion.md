# The artwork morph is exempt from the global motion setting

**Decision.** The player artwork morph follows its own Cover motion setting (default On play). The app-wide motion setting removes DECORATIVE motion only, and STATE motion stays.

**Rejected.** Gating the morph on the global setting; removing the morph when motion is reduced.

**Why.** The morph is the shape change the user picks in Cover shape and the signal that playback started. Tying it to the global switch either hid a setting the user had chosen or animated against their wishes.

**Revisit when.** An accessibility report showing the morph harms a reduced-motion user, in which case reduced motion should force Cover motion off.
