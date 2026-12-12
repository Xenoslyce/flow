# Live streams (Twitch and Kick)

Share or paste a `twitch.tv/<channel>` or `kick.com/<channel>` link and Flow plays the
stream live with its chat. Nothing is stored: no follows, no history, no settings, no
Room tables. Code lives in `data/live/` (network and parsing) and `ui/screens/live/`
(screen, player, chat pane).

## How playback works

- **Twitch.** One GraphQL call to `gql.twitch.tv` with Twitch's public web Client-ID asks
  for a `PlaybackAccessToken`. The signed token goes to `usher.ttvnw.net` as the query of
  the channel's HLS playlist. This is the same logged-out path that DuoX-TV
  (`TwitchSource.java`, Apache-2.0) and Xtra (`PlayerRepository.kt`, AGPL, read only) use.
- **Kick.** `GET kick.com/api/v2/channels/<slug>` returns `playback_url`. Flow only plays
  it when it is `https`, port 443, ends in `.m3u8` and is on `*.playback.live-video.net`
  or `stream.kick.com`, the same check DuoX-TV makes (`KickSource.java`).
- No ad-dodging proxies (they see the user's IP) and nothing that gets around Cloudflare or
  other bot checks. If Kick refuses the request, the screen says so and offers the website.

### Why the screen owns its own ExoPlayer

The music player is a `MediaSession` service built for queues, offline files and
background audio. A live stream has no queue, no seek bar, no download and no resume
point, and pausing it should pause video in front of you rather than a song. So, like
`PlayerAnimatedArtwork`, the live screen runs its own short-lived ExoPlayer that is
released when the screen closes. Background play and picture in picture are a later step.

## How chat works

Both chats are read-only and anonymous.

- **Twitch** uses the public IRC-over-WebSocket server `irc-ws.chat.twitch.tv` with the
  anonymous `justinfanNNNNN` nick that read-only clients use (DuoX-TV and Xtra both do).
- **Kick** moved its chat from Pusher to Centrifugo in late 2026. Flow asks
  `web.kick.com/api/v1/realtime/connection` for the socket address (accepted only on
  `*.platform.kick.com/connection/websocket` over `wss`, as KickTalk also checks), gets a
  guest token, and subscribes to `chatrooms.<id>.v2`.

### Why the Centrifugo client is hand-written

Flow needs four frames of the Centrifugo JSON protocol: connect, subscribe, ping and
publication. The official `centrifuge-java` SDK (from memory, not rechecked) is built around
Protobuf and brings its own runtime and reconnect logic, which Flow already has in
`LiveChatReader`. A ~150 line parser (`KickChatJson.kt`) with unit tests is smaller and
easier to read than a new dependency.

### Emotes

Channel emotes from 7TV, then BetterTTV, then FrankerFaceZ, then each one's global set.
Twitch's own emotes come from the `emotes` tag on each message; Kick's are inline
`[emote:<id>:<name>]` codes. 7TV is looked up by Twitch user id or Kick user id (KickTalk
does the same, `ChatProvider.jsx`). A failed emote lookup just means plain text.

## Login options (not built)

Nothing below is built. Logging in means Flow would hold a token that can act as you, so
it waits on a yes from Bandit, and Flow must never see a password.

### What logging in would add

| | Twitch | Kick |
|---|---|---|
| Followed channels, live now | yes | yes |
| Sending chat messages | yes | yes |
| Your sub and follower emotes | yes | yes |
| Fewer ads, ad-free for subs | partly, see below | not known |

### Twitch

1. **Device code flow (recommended).** Flow shows a short code, you type it at
   `twitch.tv/activate` in any browser, and Twitch hands Flow a token for only the scopes
   it asked for. Flow never sees your password. DuoX-TV does exactly this with
   `user:read:follows` only (`TwitchAccount.java`), and Xtra offers it as one of its
   options (`LoginActivity.kt`). Scopes Flow would want: `user:read:follows` (followed
   streams), `user:read:emotes` (your emotes, Helix `chat/emotes/user`), and
   `user:write:chat` or `chat:edit` (sending messages). Each one is a separate thing to
   say yes to.
2. **Website login inside a WebView**, then reading the `auth-token` cookie. Xtra does this
   to get a token that works with Twitch's own GraphQL, which is what makes sub-only
   streams and ad-free playback for subscribers work. The catch: the app sits next to
   your password while you type it, and Twitch has been adding "integrity" checks to that
   path (Xtra carries an integrity dialog for it, `ui/common/IntegrityDialog.kt`). Not recommended for Flow.

A device code token is a Helix token, not a web token. It covers follows, emotes and chat,
but it will not unlock ad-free playback for your subs. That needs option 2.

### Kick

1. **Kick's official OAuth** (from memory, to be checked against Kick's developer docs
   before any work): an OAuth 2.1 flow with PKCE at `id.kick.com`, which needs a Kick
   developer app registered for Flow. You log in on Kick's own page in the browser, so
   Flow never sees the password. This is the only option that fits Flow's rules.
2. **Website login, then copying cookies** (`session_token`, `kick_session`, XSRF). KickTalk
   opens kick.com in a login window and reads the `session_token` cookie
   (`ipcHandlers.js`). KCIKTV goes further and captures Kick's bot-check (Kasada `KPSDK`)
   headers from its WebView to replay them (`LoginActivity.kt`). Replaying bot-check
   headers is out of bounds for Flow, and cookie copying means holding a full session.

### Recommendation

Start with Twitch's device code flow with `user:read:follows` and `user:read:emotes`
only, so Flow can show who you follow that is live and draw your own emotes. Add chatting
as its own yes. For Kick, check the official OAuth docs first; skip anything cookie or
bot-check based. Either one needs a place to keep the token (encrypted settings, not
Room) and that is a new stored setting, so it gets asked about first.

## Known limits of the first slice

- No background play, picture in picture, or notification.
- No audio-only mode: ExoPlayer won't pick Twitch's audio-only rendition while video
  renditions exist.
- Links open from share or paste only. Tapped Twitch links in YouTube descriptions still
  go to the browser.
- Kick subscription and gift events are not shown yet. Twitch's are shown as notices.
- 7TV zero-width emotes draw next to the emote instead of on top of it.
