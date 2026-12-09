# A missing field renders provisionally, never as a plausible fallback

**Decision.** An absent title, artist or duration renders as a skeleton or an em dash in the metadata tier, at the row's final height, until the record completes. It never renders a channel name, a filename or "Unknown Title" as if it were data.

**Rejected.** Showing the channel name in the artist slot; showing the video id as the title; showing "Unknown Title".

**Why.** Liked rows showed "Unknown Title" with a correct thumbnail (1.2) and the song screen showed "Yazida - Topic" (1.1). Both looked like data, so nobody could tell they were waiting for a completion job that never ran.

**Revisit when.** Never for the artist slot. For titles, only if the completion job is proven to finish within one frame budget on a device.
