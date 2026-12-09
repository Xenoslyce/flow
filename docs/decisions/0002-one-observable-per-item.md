# Metadata resolves through one observable per item id

**Decision.** Every surface that shows an item (row, mini player, full player, notification, Details sheet) reads the same flow keyed by the item id. No surface keeps a snapshot.

**Rejected.** A copy per surface refreshed on navigation; passing the resolved record down as a parameter at open time.

**Why.** The song screen kept showing "Yazida - Topic" while the Details sheet over it had already resolved "Yazida" (ground truth 1.1). The correct value existed; one surface held a stale copy.

**Revisit when.** A measured cost: profiling on a device shows the shared flow causing recomposition or memory pressure that a snapshot would avoid, with numbers.
