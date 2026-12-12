"""The data half of the in-place upgrade check (scripts/ultra/upgrade.sh).

Works on copies of the app's own files that upgrade.sh pulls from the emulator, so nothing here talks to a
device. Every command prints what it did as one JSON object.

  upgrade_data.py create DB SCHEMA_JSON      make DB the way Room would at that schema (when the first run made none)
  upgrade_data.py seed DB NOW_MS             add a playlist holding one video, and that video in the watch history
  upgrade_data.py counts DB                  rows in every table
  upgrade_data.py check DB SEEDED BEFORE [SCHEMA_JSON]
                                             the seeded rows unchanged, no table lost, rows per table against BEFORE,
                                             and, with SCHEMA_JSON, the identity hash Room wrote against it
  upgrade_data.py pref-seed FILE KEY         set a boolean setting to true in a Preferences DataStore file
  upgrade_data.py pref-get FILE KEY          read a boolean setting back
"""

import json
import sqlite3
import sys
from pathlib import Path

PLAYLIST_ID = "ultra-upgrade-check"
VIDEO_ID = "UltraUpgr01"
ROOM_TABLES = {"android_metadata", "sqlite_sequence", "room_master_table"}


def tables(db):
    rows = db.execute("SELECT name FROM sqlite_master WHERE type = 'table'").fetchall()
    return sorted(name for (name,) in rows if name not in ROOM_TABLES and not name.startswith("sqlite_"))


def row_for(db, table, values):
    """A full row for [table]: [values] where given, and a plain empty value for any other NOT NULL column."""
    row = {}
    for _, name, kind, not_null, default, _ in db.execute(f"PRAGMA table_info(`{table}`)"):
        if name in values:
            row[name] = values[name]
        elif not_null and default is None:
            row[name] = 0 if kind.upper() in ("INTEGER", "REAL") else ""
    return row


def create(path, schema_path):
    schema = json.loads(Path(schema_path).read_text())["database"]
    db = sqlite3.connect(path)
    for entity in schema["entities"]:
        name = entity["tableName"]
        db.execute(entity["createSql"].replace("${TABLE_NAME}", name))
        for index in entity.get("indices", []):
            db.execute(index["createSql"].replace("${TABLE_NAME}", name))
    for view in schema.get("views", []):
        db.execute(view["createSql"].replace("${VIEW_NAME}", view["viewName"]))
    for query in schema.get("setupQueries", []):
        db.execute(query)
    db.execute(f"PRAGMA user_version = {int(schema['version'])}")
    db.commit()
    db.close()
    return {"created": True, "version": schema["version"], "identityHash": schema["identityHash"]}


def seeds(now_ms):
    return {
        "videos": {
            "id": VIDEO_ID,
            "title": "Upgrade check video",
            "channelName": "Flow Ultra",
            "channelId": "UCultraupgradecheck",
            "duration": 60,
            "viewCount": 1,
            "timestamp": now_ms,
            "savedAt": now_ms,
            "isMusic": 0,
        },
        "playlists": {
            "id": PLAYLIST_ID,
            "name": "Upgrade check",
            "isPrivate": 1,
            "createdAt": now_ms,
            "videoCount": 1,
            "isMusic": 0,
            "isUserCreated": 1,
            "position": 0,
        },
        "playlist_video_cross_ref": {
            "playlistId": PLAYLIST_ID,
            "videoId": VIDEO_ID,
            "position": 0,
            "addedAt": now_ms,
        },
        "watch_history": {
            "videoId": VIDEO_ID,
            "position": 30_000,
            "duration": 60_000,
            "timestamp": now_ms,
            "title": "Upgrade check video",
            "channelName": "Flow Ultra",
            "channelId": "UCultraupgradecheck",
            "isMusic": 0,
            "isShort": 0,
            "isLocal": 0,
        },
    }


def seed(path, now_ms):
    db = sqlite3.connect(path)
    present = set(tables(db))
    seeded = {}
    for table, values in seeds(int(now_ms)).items():
        if table not in present:
            raise SystemExit(f"The first install's database has no {table} table")
        row = row_for(db, table, values)
        columns = ", ".join(f"`{c}`" for c in row)
        marks = ", ".join("?" for _ in row)
        db.execute(f"INSERT OR REPLACE INTO `{table}` ({columns}) VALUES ({marks})", list(row.values()))
        seeded[table] = row
    db.commit()
    # The app reads the file with its write-ahead log gone, so everything has to be in the file itself.
    db.execute("PRAGMA wal_checkpoint(TRUNCATE)")
    db.close()
    return seeded


def counts(path):
    db = sqlite3.connect(path)
    result = {table: db.execute(f"SELECT COUNT(*) FROM `{table}`").fetchone()[0] for table in tables(db)}
    db.close()
    return result


def check(path, seeded_path, before_path, schema_path=None):
    seeded = json.loads(Path(seeded_path).read_text())
    before = json.loads(Path(before_path).read_text())
    db = sqlite3.connect(path)
    db.row_factory = sqlite3.Row
    problems = []
    kept = {}
    for table, row in seeded.items():
        keys = {k: v for k, v in row.items() if k in ("id", "videoId", "playlistId")}
        where = " AND ".join(f"`{k}` = ?" for k in keys)
        found = db.execute(f"SELECT * FROM `{table}` WHERE {where}", list(keys.values())).fetchone()
        if found is None:
            problems.append(f"the seeded {table} row is gone")
            kept[table] = False
            continue
        changed = [k for k, v in row.items() if found[k] != v]
        # The app keeps a playlist's video count itself, so only a lost row or a changed name counts there.
        changed = [k for k in changed if not (table == "playlists" and k == "videoCount")]
        if changed:
            problems.append(f"the seeded {table} row changed: {', '.join(changed)}")
        kept[table] = not changed
    after = {table: db.execute(f"SELECT COUNT(*) FROM `{table}`").fetchone()[0] for table in tables(db)}
    lost_tables = sorted(set(before) - set(after))
    if lost_tables:
        problems.append(f"tables gone: {', '.join(lost_tables)}")
    fewer = {t: (before[t], after[t]) for t in before if t in after and after[t] < before[t]}
    version = db.execute("PRAGMA user_version").fetchone()[0]
    identity = None
    if "room_master_table" in {n for (n,) in db.execute("SELECT name FROM sqlite_master WHERE type = 'table'")}:
        got = db.execute("SELECT identity_hash FROM room_master_table WHERE id = 42").fetchone()
        identity = got[0] if got else None
    expected = None
    if schema_path:
        schema = json.loads(Path(schema_path).read_text())["database"]
        expected = {"version": schema["version"], "identityHash": schema["identityHash"]}
        if version != schema["version"]:
            problems.append(f"database version {version}, the new build's schema is {schema['version']}")
        if identity != schema["identityHash"]:
            problems.append(f"identity hash {identity}, the new build's schema has {schema['identityHash']}")
    db.close()
    return {
        "ok": not problems,
        "problems": problems,
        "kept": kept,
        "version": version,
        "identityHash": identity,
        "expected": expected,
        "fewerRows": fewer,
        "before": before,
        "after": after,
    }


# Preferences DataStore files are one protobuf message: map<string, Value> preferences = 1, where
# Value's field 1 is a boolean. Appending one more map entry is valid protobuf and the last one wins.
def varint(value):
    out = bytearray()
    while True:
        byte = value & 0x7F
        value >>= 7
        if value:
            out.append(byte | 0x80)
        else:
            out.append(byte)
            return bytes(out)


def read_varint(data, i):
    shift = value = 0
    while True:
        byte = data[i]
        i += 1
        value |= (byte & 0x7F) << shift
        shift += 7
        if not byte & 0x80:
            return value, i


def fields(data):
    i = 0
    while i < len(data):
        key, i = read_varint(data, i)
        number, wire = key >> 3, key & 7
        if wire == 0:
            value, i = read_varint(data, i)
        elif wire == 1:
            value, i = data[i : i + 8], i + 8
        elif wire == 2:
            length, i = read_varint(data, i)
            value, i = data[i : i + length], i + length
        elif wire == 5:
            value, i = data[i : i + 4], i + 4
        else:
            raise ValueError(f"wire type {wire}")
        yield number, wire, value


def pref_entries(data):
    entries = {}
    for number, wire, entry in fields(data):
        if number != 1 or wire != 2:
            continue
        key = value = None
        for n, _, v in fields(entry):
            if n == 1:
                key = bytes(v).decode()
            elif n == 2:
                value = v
        if key is not None:
            entries[key] = value
    return entries


def pref_seed(path, key):
    file = Path(path)
    data = file.read_bytes() if file.exists() else b""
    name = key.encode()
    value = b"\x08\x01"
    entry = b"\x0a" + varint(len(name)) + name + b"\x12" + varint(len(value)) + value
    file.write_bytes(data + b"\x0a" + varint(len(entry)) + entry)
    return {"key": key, "value": True, "keysBefore": len(pref_entries(data))}


def pref_get(path, key):
    file = Path(path)
    if not file.exists():
        return {"key": key, "found": False, "file": False}
    entries = pref_entries(file.read_bytes())
    if key not in entries:
        return {"key": key, "found": False, "file": True, "keys": len(entries)}
    flag = None
    for n, wire, v in fields(entries[key]):
        if n == 1 and wire == 0:
            flag = bool(v)
    return {"key": key, "found": True, "value": flag, "keys": len(entries)}


def main(argv):
    command, args = argv[1], argv[2:]
    result = {
        "create": lambda: create(*args),
        "seed": lambda: seed(*args),
        "counts": lambda: counts(*args),
        "check": lambda: check(*args),
        "pref-seed": lambda: pref_seed(*args),
        "pref-get": lambda: pref_get(*args),
    }[command]()
    print(json.dumps(result, sort_keys=True))


if __name__ == "__main__":
    main(sys.argv)
