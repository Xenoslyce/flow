# Flow, personal fork

> [!WARNING]
> **This is a personal fork of [Flow](https://github.com/Flow-Tube/Flow), made for my own use.** It isn't affiliated with, endorsed by or supported by the Flow team.
>
> - Builds from here are unofficial. Please don't report problems with them to the Flow project.
> - There's no support: issues and pull requests here aren't watched.
> - Things change when I need them to and can break without warning.
> - If you want Flow, get it from the [official repository](https://github.com/Flow-Tube/Flow).

## What's different, and where to find it

On top of upstream Flow, this fork adds:

- **Scrobble videos as music:** a video's menu or the video player's settings > Scrobble as music, for the video or its whole channel. Settings > Scrobbling > Treated as music lists them all.
- **Last.fm history import:** Settings > Scrobbling > Last.fm > Import Last.fm history. Pick the scrobbles export and the loved tracks export together, CSV or JSON.
- **YouTube Music history:** Settings > Backup & restore > YouTube and Google Takeout > Import from Google Takeout. With History exported as JSON and My Activity included, plays and liked songs also teach music recommendations.
- **ReplayGain for your own files:** Settings > Playback > Music > ReplayGain, or the music player's menu > Audio Effects. Needs Normalize volume on.
- **Hi-res output:** Settings > Playback > Music > Hi-res output, or the music player's menu > Audio Effects. Applies the next time music starts.
- **AutoEQ import:** Settings > Playback > Equalizer > Presets > Import a file (or paste the text). GraphicEQ.txt works too.
- **An equalizer preset per output:** Settings > Playback > Equalizer > Presets > Per output.
- **Open audio files from other apps:** open any audio file in a file manager and pick Flow. The rest of its folder queues after it.
- **Track order in folders:** music folders play in disc and track order; the sort menu has Track number.
- **Cover art for local songs:** a local song's menu > Find cover art. Covers come from MusicBrainz and the Cover Art Archive; your files aren't changed.
- **Updates from this repository:** Settings > Check for Updates. The GitHub token row under it is only needed if this repository goes private.
- **Better song recognition:** Music tab > Recognize music, or the Recognize song quick settings tile. Flow sends short growing samples and stops at the first match, retries on bad connections and server errors, and shows Open in links from song.link.

Each build merges the newest upstream code first. Flow's own README is [here](../README.md).

## Credits

Song recognition improvements take ideas from [Audile](https://github.com/AudileTeam/Audile), Copyright (C) 2023-2026 Aleksey Saenko, GPL-3.0-or-later.

## License

GPL-3.0, the same as Flow. See [License](../License).
