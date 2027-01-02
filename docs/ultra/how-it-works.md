# How Flow Ultra picks music

*Flow Ultra's music side, explained the way upstream Flow's [How it works](https://flow-tube.org/how-it-works) page explains FlowNeuro. Everything here runs on your phone. Numbers are the ones in the code as of 26 Dec 2026.*

Upstream Flow's video engine is unchanged in Ultra, so its page still describes the video side. Music is where Ultra goes its own way: it learns from your whole listening history, builds its own radio, has two small on-device models that listen to songs and read their lyrics, and a DJ that says why each song plays.

---

## 01 · What teaches it

- **A song counts at 50%.** Playing half of a song, or liking it, counts as a listen.
- **Under 5 seconds teaches nothing.** That's treated as a mis-tap. A skip after that counts against the song and, over several skips, against the artist.
- **Likes and dislikes beat plain plays.** The player has a heart and a thumbs-down. A dislike is stronger evidence than a skip.
- **Replays count.** Rewinding to hear a part again counts as one more full listen, and adding a song with Play next or Add to queue is read as a strong yes.
- **Sessions break after 30 minutes** of silence. "Played together" and "played next" only count inside a session.
- **Your whole history comes in.** A Last.fm import is matched to the same song across YouTube, SoundCloud, Bandcamp and your own files, so one song is one song no matter where it played.

Code: `data/recommendation/music/MusicBrainModels.kt`, `MusicBrainEngine.kt`.

## 02 · It remembers what you love

- **Music memory (ACT-R).** A memory formula from psychology: songs you played often and recently score high. It powers On Repeat and gives radio its "you'll want this again" pull.
- **Rotation fades by day** (×0.85 a day), so last month's obsession doesn't crowd out this week's.
- **Every song keeps its last 8 play times**, and a monthly ledger keeps three years of play counts, so Ultra knows a song you played to death two summers ago.
- **Overdue favourites come back.** A song with 8 or more plays that you haven't touched in two months can return as a faded favourite.

## 03 · What comes next

- **Transitions lead.** Ultra counts how often song B followed song A in a session. In a test on public listening data from 400 people, this "what came right after" signal found the real next song about 8 times more often than "what you play a lot".
- **The next-song model.** A tiny model, trained on your phone, reads your last 16 songs and guesses the next one, so it can follow habits you've never played as an exact pair. It needs 1,000 listens to start, trains only while nothing is playing, and retrains after every 300 new listens.
- **It has to win to switch on.** After training it replays your later plays (at least 200 tests) and checks how often the real next song was in its top 10, against transitions alone. It feeds radio only if it beats them, and radio then takes the stronger of the two so nothing counts twice.

Code: `data/recommendation/music/nextsong/`.

## 04 · Radio starts from YouTube Music's

Autoplay and Start radio begin from YouTube Music's own radio for the song (for autoplay after a queue of several songs, the song playing as the queue nears its end), because it knows which songs go together from everyone's listening, and its chips (Familiar, Discover, Deep cuts, genres) stay in Up next. Ultra ranks within that list with your history, never moving a song more than five places ahead of where YouTube Music put it, adds songs from your files and your listening only when they fit the song (section 05), and plays one version of each song. A SoundCloud upload or a file starts from the same song on YouTube Music when Flow can find it, past an uploader's tag after the title or a credit naming four accounts, and otherwise from one of the same artist's own songs there. Flow's own station takes over when YouTube Music has no radio for a song, on Start radio too, but a SoundCloud upload or a file plays what SoundCloud and your other sources find for it first, waiting for them, and gets the station only when they find nothing: the station knows nothing of an underground upload and followed whatever YouTube lists beside it. Flow asks YouTube Music signed out, and for a song few people play its signed-out radio has nothing to go on and fills with whatever is popular anywhere (nursery rhymes, New Year's songs), where the official app, signed in, still has your account. Such a radio is cold: fewer than three of its first 20 songs are by artists you play (the song's own artist counts twice at most). Flow then restarts it from a song near the seed, in YouTube's up next or YouTube Music's related songs, by an artist you play, and with none drops it and lets your other sources open the radio, without the station; a refill that comes back cold is dropped the same way. The other sources get up to four seconds to land in each batch, so a radio's first songs aren't all YouTube Music's. Every range is in the radio menu:

| Range | What's in it |
|---|---|
| This artist | Just the artist: their albums, their channel and your files |
| Like this | Its YouTube Music radio, with your other sources mixed in |
| Related | Artists listed as related to where it starts |
| Wider | The artists around those, one step further out |
| Explore | Neighbours in its genre, from your tags and a search |

- **At most two songs per artist in any ten in a row**, except on This artist, where every song the artist is credited on is fair game.
- **It won't start if it can't keep that promise.** Below ten songs it says so instead of looping.
- **Fan edits stay out.** SoundCloud "fixed" edits, added intros, 8D and bass-boosted copies are filtered. Sped-up and slowed versions stay, but a radio plays one version of each song.
- **It keeps score against YouTube Music.** Every radio song counts as played or skipped under the source that brought it, next to YouTube Music's radio in its own order. A source you skip clearly more than YouTube Music's own gets half its share until it does better, and if the songs your taste moves up do worse, YouTube Music's order stays. Settings › Playback › Radio mix shows the numbers. They're a rough guide, since songs you know get skipped less.
- **It writes down what it decided.** Each radio's YouTube Music list, in YouTube Music's order, the songs it served with how many each source brought in each batch, what started it and the dial settings it started with, every move the player made and how each song ended go into a log on your phone, so Ultra can be judged against YouTube Music's radio later on your own listening. Settings › Playback › Radio mix › Save radio log writes it to a file you can send.

Code: `player/radio/MusicRadioSession.kt`, `player/radio/RadioScoreboard.kt`, `player/radio/RadioLog.kt`, `data/recommendation/music/station/`, `player/radio/RadioEdits.kt`.

## 05 · Every song has a reason, but a reason isn't enough

A song from your files or your listening joins a radio only with two of four ties:

- its artist is the starting song's, or one YouTube Music's radio played for it
- your sittings tie it to the starting song: it keeps that song company across your whole history, Last.fm years included, or the next-song model has it among its likeliest songs after it
- your sittings tie it to the scene: it keeps company with two or more of the songs YouTube Music's radio opened with, even if it never met the starting song
- its sound fingerprint is close

An artist's crossover song shares only the artist, the next-song model also reads the hour, and a fingerprint alone isn't sure enough, so one tie never does it.

"Keeps company" comes from every listen in your history, not just what Flow has in its working memory. Two songs keep company when they play within five songs of each other in the same sitting (no gap over 30 minutes). They're scored by how many sittings hold both against how many hold each, so a song you play with everything is nobody's close neighbour, and a pair seen only a couple of times counts for little. Each song keeps its closest 64. Songs it ties in that Flow had forgotten come back to radio when your history knows a YouTube copy of them, saying which song they keep company with. Among the songs that fit, the "your listening" lane takes its picks from reasons that take turns, so no single reason runs the station, and no artist comes up more than twice. Each reason is something your history actually shows:

- a past month's clear most-played song ("your top song in March")
- a song you played this same month last year
- a favourite that has rested two months or more
- a song from the same decade, but not the same year
- songs that share a word in the title, a cover's colours, or the hour you usually play them

The reason shows on each song in Up next, and the DJ says it out loud.

Code: `player/radio/RadioFit.kt`, `data/recommendation/music/company/`, `player/radio/WildRadio.kt`, `data/recommendation/music/MusicWildLedger.kt`.

## 06 · The Blend dial

Comfort, Blend and Wild set how much of radio is songs you know, songs near them, and artists you've never heard. The dial starts 35% of the way toward Wild. Separately, Ultra learns your appetite for new artists from what you keep and what you skip, kept between 5% and 95%.

## 07 · It listens to songs, and reads them

Two small models, downloaded once and run on the phone. Settings › Your taste shows how many songs each has done.

- **Mood from sound** (YAMNet, Apache 2.0). The first time a song plays, it listens to 12 seconds starting 30 seconds in, and scores it on genres and moods (happy, sad, tender, exciting, angry, scary). A background job catches up the rest of your history, faster for downloaded songs. It also keeps each song's sound fingerprint: the model's own 1,024 numbers, folded to 256. Flow stations, radio's fit check and "closest in sound" compare those, with your library's average sound taken off. The genre and mood scores don't stand in for a missing fingerprint, since the match check found them no better than chance.
- **Lyrics meaning** (potion-base-8M, MIT). Once a song has played 30 seconds, it reads the lyrics and keeps a compact fingerprint of what they're about (256 numbers). Music search uses it: "About this, from songs you've played" finds your songs whose lyrics match what you typed.
- **See it per song.** A song's menu › Details › "What Flow knows" shows your plays, the mood and sounds it heard, and your closest songs by sound and by lyrics.

- **Check it yourself.** Settings › Your taste › Check closest-song matches tests each way of matching on your own library: for up to 300 songs, how often the closest song is by the same artist, next to what random picks would score. Artist is only a stand-in for "sounds like", but it moves when a method gets better, so the methods get tuned by that number.

Code: `data/recommendation/music/mood/`, `data/recommendation/meaning/`.

## 08 · The DJ

Between songs, the DJ says why the next one plays, in an on-device voice. It only says things the ranking really used or your history shows: the reason from section 05, a run of new songs, a song playing from your downloads. Most lines have two to four wordings, chosen by the two songs, so it doesn't repeat itself word for word. It's one switch in Up next.

## 09 · What stays on your phone

- Your listening profile, the next-song model and both models' readings are files in the app's private storage.
- Nothing is sent anywhere to train or score. The models are downloaded once; after that they run offline.
- What does leave: the searches and lookups any music app makes to play songs (YouTube Music, SoundCloud, Bandcamp), lyrics lookups, and MusicBrainz lookups when you ask for a song's credits.

---

Every rule here is in the source, under GPL-3.0, alongside upstream Flow's. What Ultra changed in upstream's files, and why, is in [divergence-log.md](divergence-log.md).
