# Every file write is bounded by the download root and an ownership marker

**Decision.** Flow writes or rewrites a file only inside its download root and only when the file carries Flow's ownership marker or has a matching download or details record. Writes are atomic and never replace a valid tag with a worse one.

**Rejected.** Repairing any audio file the scanner sees; writing in place without a temporary file.

**Why.** Repair and tag write-back can touch thousands of files. Without the bound, one bad resolution pass could rewrite the user's own rips, which Flow has no record of and no way to undo.

**Revisit when.** A user-initiated, per-file write from the Details sheet with an explicit confirmation, which may go outside the root for that one file.
