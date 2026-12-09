# A channel-derived artist never enters file tags

**Decision.** Tag writes take artist values only from an embedded tag, a details record from an auto-generated artist channel, or the user's confirmation. A fan-upload or lyric channel name never becomes an ARTIST tag.

**Rejected.** Writing whatever the player showed; stripping " - Topic" from any channel name and writing it.

**Why.** Channel names reached the artist slot (1.1) and lyric-channel names would have been stamped into files permanently, where Flow cannot tell them apart from real tags later.

**Revisit when.** A channel classifier with measured precision on the user's own library, reviewed through the conflict surface.
