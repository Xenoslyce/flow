# Encrypted backups (plan)

Status: one-tap sealed full backups and their restore are built (divergence log entry 11). The switch below, which
seals every backup including the scheduled ones, needs two new stored settings, and those wait for Bandit's yes.

## As built

- The Backup page has an "Encrypted full backup" row. It asks for a passphrase twice (at least 8 characters), then
  seals a full backup and the open profile's sign-ins into one file. The passphrase is asked each time and never kept.
- Picking a sealed file as a full backup, on the Backup page or in onboarding, asks for its passphrase. A wrong
  passphrase, a damaged or cut file, or a file from a newer version fails with nothing changed.
- While sealing, the plain master backup sits in the app's own cache (`sealed_master_plain.zip`) and is deleted once
  it is sealed. The sign-ins never go in a file: they are written straight into the sealed stream.
- A restore opens the sealed file as a stream, so the sign-ins stay in memory. Only the plain master backup lands in
  the cache, for the master restore to read, and it is deleted afterwards. The rest of the stream is read to its end
  before anything is restored, so the last chunk's tag is checked too.
- Both cache files have rows in the store inventory (`store_inventory.tsv`), as `StoreScopeGuardTest` asks.

## What it does

- A switch on the Backup screen, "Encrypt backups", asks for a passphrase twice and says plainly that a
  forgotten passphrase can't be recovered.
- Every backup the app writes (data, brain, master, and the scheduled ones) goes out sealed while the switch is on.
- A restore looks at the file's first bytes. A sealed file asks for its passphrase; a plain file restores as today.
  So every backup made before this still restores, and turning the switch off changes nothing already written.

## What is stored, and where

- The passphrase is never stored. Bandit's rule: store keys or tokens, not passwords.
- Scheduled backups run with nobody there to type it, so the switch stores the key derived from the passphrase
  and its salt, sealed with `KeystoreSecretBox` (an AES-GCM key that never leaves the Android Keystore). Copying
  the preferences file off the phone gives nothing usable.
- Two new preference keys: the switch, and the sealed key with its salt. Nothing else changes and the Room schema
  is untouched.

## File format

One envelope wraps any backup file, so the zip and JSON layouts inside stay exactly as they are.

```
magic      8 bytes   "FLOWENC" 0x01
kdf        1 byte    1 = Argon2id
memory     4 bytes   KiB (65536)
passes     1 byte    3
lanes      1 byte    1
salt      16 bytes
prefix     7 bytes   random per file
chunks...            AES-256-GCM, 64 KiB of plaintext each, 16-byte tag
```

- Chunk nonce: the 7-byte prefix, a 4-byte chunk counter and one byte that is 1 only on the last chunk.
  The header is the additional data of every chunk. A truncated, reordered or spliced file fails to open
  instead of restoring part of a backup.
- Chunking keeps memory flat: a large brain or master backup never sits whole in memory to check one tag.
- Argon2id comes from Bouncy Castle, already a dependency; AES-GCM is `SyncCrypto.seal` and `SyncCrypto.open`.
  No new library.

## Where it plugs in

- Writing: `BackupRepository` (data, brain, master and the folder variants) and `ProfileSlices.exportMaster`
  open their output through one `BackupSeal.output(stream)` that returns the stream itself when the switch is off.
- Reading: every restore path already opens one input stream (or copies to `master_restore.zip`). It goes through
  `BackupSeal.input(stream, passphrase)` first, which returns the plain stream for a plain file.
- The restore screen gets one passphrase prompt, shown only for a sealed file. Strings go at the end of strings.xml.

## Tests (new files only)

- Round trip at 0, 1, 64 KiB, 64 KiB + 1 and 5 MiB.
- A flipped byte, a dropped last chunk, two chunks swapped and a wrong passphrase each fail to open.
- A plain backup made by the current code still restores through the new reader.
- The stored key opens nothing without the Keystore (Robolectric fake keystore).
- As built: `BackupSealTest` and `SealedBundleTest` on the JVM, and `SealedBackupRoundTripTest` on an emulator.
  `scripts/ultra/roundtrip.sh` runs that one in two phases: it seeds sign-ins and settings and seals a backup, the
  app is uninstalled, and a clean install restores the file, refusing a wrong passphrase first with nothing changed.
  CI runs it with `bench_classes=roundtrip`. The script fails a phase whose test was skipped, and quotes the test's
  own log lines in its report.
- Proven on fork CI run 159 (`4faecac34`, API 34 emulator): the first install sealed a 3,365-byte backup with made-up
  sign-ins and none of them readable in it; after the uninstall the first install's Keystore key was gone, and the
  clean install refused a wrong passphrase with nothing changed, then restored every sign-in and the setting. Run 156
  passed the same way before the skip check existed.

## Sign-ins

Bandit's brief asks for service sign-ins in the backup, restorable on a different phone, as tokens or session keys
and never passwords where the service allows. Today none of them travel: the scrobble accounts live in their own
store (`ScrobbleStore`, not read by `BackupRepository`), sealed to this phone's Keystore; Discord's tokens sit in
the no-backup folder under their own Keystore key; and `proxy_password`, `translation_api_key` and `sb_user_id` are
on the settings backup's excluded list.

- Only a sealed backup carries them. A plain backup stays exactly as today, with no secret in it.
- On export they are opened from the Keystore and written inside the envelope as their own part: the scrobble
  session keys and tokens (Last.fm, Libre.fm, ListenBrainz and the others the app has), the viewer's own Last.fm
  API key and secret, and the webhook addresses.
- The other sign-ins the app keeps go the same way: the Discord presence link (the tokens Discord gave at sign-in,
  the account it showed and whether it was on; github builds only, a foss build carries and restores none), the
  SponsorBlock private user id, and the translation server's API key. The settings backup leaves the last two out.
- They belong to the profile that was open. A restore into another profile puts the rest back and says the
  sign-ins weren't.
- The sync group's WebDAV login stays out. `StoreCredentials` says it is never in settings, backups or sync.
- On restore they are sealed again with the new phone's Keystore before they are stored, so they are never kept in
  the clear on either phone.
- The proxy only takes a password, so it stays out unless Bandit wants it in.

## Open question for Bandit

- OK to add the two preference keys (the switch, and the sealed key with its salt)?
