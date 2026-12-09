# Album identity uses the folder only as a disambiguator

**Decision.** With an album artist tag, an album is (album artist, album). Without one, it is (album, folder path). Without an album tag, it is the folder path, shown as Unknown album. The folder is never displayed as an album or artist name.

**Rejected.** Album title alone (merges every "Greatest Hits"); album plus track artist (splits an album per featured artist); folder alone (splits multi-disc rips).

**Why.** 6964 songs resolved to 1079 albums and one album split into six rows, one per featured-artist string, because no album-artist anchor existed (1.6).

**Revisit when.** A library where albums with no album artist tag routinely span folders, shown by the conflict surface's counts.
