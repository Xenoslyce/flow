# A lazy-list key is never display text

**Decision.** Keys come from entity identity (song id, MediaStore id, album key, artist key, index row id), with type and position added where one identity can appear twice in a list.

**Rejected.** Title or joined-artist keys; literal prefixes to separate a clash (the local_search_top_* stopgap); distinctBy in the composable.

**Why.** Search crashed with duplicate keys built from joined artist strings (1.4). The stopgap added literal prefixes, which hides the next clash rather than preventing it.

**Revisit when.** None. Display text is not stable and not unique by definition.
