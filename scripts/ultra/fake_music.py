#!/usr/bin/env python3
"""Flow Ultra (docs/ultra/benchmarks.md): a made-up music library for an emulator's benchmarks.

Writes COUNT silent MP3 files under OUT/Artist/Album/, each with ID3 tags (title, artist, album,
genre, track, year) and about 61 seconds long, so the library's one-minute floor keeps them.
The same COUNT always gives the same files, so two runs scan the same library.

    scripts/ultra/fake_music.py OUT [COUNT]

Never meant for a phone: bench.sh pushes these only when BENCH_FAKE_MUSIC is set.
"""
import random
import struct
import sys
from pathlib import Path

# MPEG-2 Layer III, 8 kbps, 16 kHz, mono, no CRC: a 36-byte frame holds 576 samples (36 ms).
FRAME = bytes([0xFF, 0xF3, 0x18, 0xC0]) + bytes(32)
FRAMES = 1700  # 61.2 s

ARTISTS = [
    "Nova Lane", "The Paper Kites", "Árvore", "Kofi & The Tide", "DJ Mirage", "Luna Park",
    "Señor Coconut", "Ember", "Velvet Room", "Björk Fan Club", "Static Hearts", "Mira",
    "Northbound", "Café Tacvba Tribute", "Wolf Alice Band", "Low Season", "Hélène", "Kairo",
    "The Lanterns", "Moth & Flame", "Ocean Avenue", "Rosa", "Sundial", "Zoë Kingsley",
]
WORDS = [
    "Midnight", "City", "Lights", "Gold", "River", "Heart", "Fire", "Summer", "Rain", "Echo",
    "Ghost", "Neon", "Paper", "Glass", "Dream", "Wild", "Silver", "Storm", "Velvet", "Home",
    "Señorita", "Café", "Déjà Vu", "Mañana", "Blue", "Run", "Fall", "Rise", "Away", "Again",
]
GENRES = ["Pop", "Rock", "Indie", "Electronic", "Hip-Hop", "Jazz", "Folk", "R&B", "Ambient", "Latin"]
EXTRAS = ["", "", "", "", " (Remix)", " (feat. Mira)", " - Live", " [Remastered 2011]", " (Acoustic)"]


def text_frame(frame_id: str, text: str) -> bytes:
    data = b"\x00" + text.encode("latin-1")  # ISO-8859-1, which every name here fits
    return frame_id.encode() + struct.pack(">I", len(data)) + b"\x00\x00" + data


def id3(tags: dict) -> bytes:
    body = b"".join(text_frame(k, v) for k, v in tags.items())
    size = len(body)
    synchsafe = bytes([(size >> 21) & 0x7F, (size >> 14) & 0x7F, (size >> 7) & 0x7F, size & 0x7F])
    return b"ID3\x03\x00\x00" + synchsafe + body


def safe(name: str) -> str:
    return "".join("_" if c in '/\\:*?"<>|' else c for c in name)


def main() -> None:
    out = Path(sys.argv[1])
    count = int(sys.argv[2]) if len(sys.argv) > 2 else 1000
    rng = random.Random(7)
    audio = FRAME * FRAMES
    written = 0
    album_no = 0
    while written < count:
        artist = ARTISTS[album_no % len(ARTISTS)]
        album_no += 1
        album = f"{rng.choice(WORDS)} {rng.choice(WORDS)}"
        genre = rng.choice(GENRES)
        year = str(1990 + rng.randrange(35))
        tracks = min(rng.randrange(6, 15), count - written)
        folder = out / safe(artist) / safe(f"{album} ({album_no})")
        folder.mkdir(parents=True, exist_ok=True)
        for n in range(1, tracks + 1):
            title = f"{rng.choice(WORDS)} {rng.choice(WORDS)}{rng.choice(EXTRAS)}"
            tags = {"TIT2": title, "TPE1": artist, "TALB": album, "TCON": genre, "TRCK": f"{n}/{tracks}", "TYER": year}
            (folder / safe(f"{n:02d} {title}.mp3")).write_bytes(id3(tags) + audio)
            written += 1
    print(f"Wrote {written} files under {out}")


if __name__ == "__main__":
    main()
