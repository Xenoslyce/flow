# Encrypted backups

Status: one-tap sealed full backups and their restore are built (divergence log entry 11). The Encrypt backups
switch, which seals the automatic backups too, is built (entry 13): Bandit said yes to its two stored settings on
Dec 12, 2026.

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

- A switch on the Backup screen's Auto backup tab, "Encrypt backups", asks for a passphrase twice (at least 8
  characters) and says plainly that a forgotten passphrase can't be recovered.
- While it is on, the automatic backup (the scheduled one and Back up now) is a sealed full backup: the master
  backup plus the open profile's sign-ins, the same file the one-tap encrypted export makes. It goes into the chosen
  folder as `flow_encrypted_backup.flowenc`, and each one replaces the last, as plain ones do. The backup type is
  shown as full and can't be changed while the switch is on, the same way two or more profiles fix it.
- Manual exports stay as they are. The one-tap "Encrypted full backup" row still asks for its passphrase each time,
  and the plain export rows still write plain files. (The first plan sealed every export; that would have meant a
  sealed brain or data file that only this app can open, for no gain over the full one.)
- Plain backups already in the folder stay until they are deleted. The switch's footer says so; nothing is deleted
  for them.
- A restore looks at the file's first bytes. A sealed file asks for its passphrase; a plain file restores as today.
  So every backup made before this still restores, and turning the switch off changes nothing already written.
- If this phone can no longer open the kept key (its Keystore lost it), nothing is written: not sealed, and never
  plain. The scheduled backup fails with a notification saying the passphrase is needed again, Back up now says the
  same, and the switch shows a notice. Turning the switch off and on again takes the passphrase. The scheduled run
  returns failure rather than retry, since a retry can't bring the key back; the next period runs as usual.

## What is stored, and where

- The passphrase is never stored. Bandit's rule: store keys or tokens, not passwords.
- Scheduled backups run with nobody there to type it, so the switch keeps the key Argon2id derived from the
  passphrase, with its salt and cost (55 bytes: a format byte, the cost, the salt, the key), sealed with
  `KeystoreSecretBox.sealBytes` (an AES-GCM key that never leaves the Android Keystore). Copying the settings file
  off the phone gives nothing usable, and the passphrase alone still opens every sealed backup on any phone,
  because the salt and cost are in each file's header.
- Two new settings, `encrypt_backups` and `encrypt_backups_key`, in a store of their own on the phone,
  `fork_backup_encryption` (device scoped, a row in `store_inventory.tsv`). Not in `player_preferences`: that file's
  keys go into every settings backup and sync, and `DevicePreferencesSplitTest` pins its key count. In their own
  store, no backup, sync or Android cloud backup carries them, and a restore can't turn the switch on or off (the
  app lock is kept out of backups for the same reason). The Room schema is untouched.
- One key seals every automatic backup, each file with its own random 7-byte nonce prefix, so a nonce repeated
  across two files is vanishingly unlikely: it only becomes likely at around 2^28 (268 million) backups.
- The plain master backup sits in the app's cache while it is sealed, as `sealed_master_plain_auto.zip` (its own
  name, so a scheduled run can't clash with a restore that holds `sealed_master_plain.zip`), and is deleted once
  it is sealed.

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

- `BackupEncryption` keeps the switch and the key: `turnOn(passphrase)` derives and locks the key and wipes the
  passphrase, `turnOff()` forgets both, `kept()` gives the key to seal with, and `status` drives the switch.
- `SealedBackups.exportToFolderIfOn(folder)` returns null while the switch is off, so the caller writes its plain
  backup as before. `AutoBackupWorker` and `BackupCoordinator.backUpNow` call it first. With the key lost it fails
  with `BackupKeyLostException` and writes nothing.
- Reading needs nothing new: a sealed file picked as a full backup already asks for its passphrase.
- Strings are appended at the end of strings.xml; the switch has a settings search entry, `backup.auto.encrypt`.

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
- The switch: `BackupEncryptionTest` on the JVM (off until turned on; a backup sealed with the kept key opens with the
  passphrase alone, at the app's own cost too; the passphrase is wiped and only the two settings are kept; a new
  passphrase replaces the key; off forgets it; a key that no longer opens reads as lost, never as off; a damaged or
  newer kept key reads as lost). `EncryptBackupsSwitchTest` on the emulator, as a third phase of `roundtrip.sh` on
  another clean install, does it against the real Keystore: the kept key is Keystore-locked on disk, the automatic
  backup is sealed without the passphrase and shows no secret, the passphrase alone restores it and the switch
  stays on, and once the Keystore entry is deleted the backup writes nothing.
- Proven on fork CI run 159 (`4faecac34`, API 34 emulator): the first install sealed a 3,365-byte backup with made-up
  sign-ins and none of them readable in it; after the uninstall the first install's Keystore key was gone, and the
  clean install refused a wrong passphrase with nothing changed, then restored every sign-in and the setting. Run 156
  passed the same way before the skip check existed.
- The switch, proven on fork CI run 162 (`8acdd7a14`, API 34 emulator): on another clean install the automatic backup
  sealed 2,982 bytes with the kept key and no passphrase asked, the passphrase alone restored it, and once the Keystore
  lost the key the backup wrote nothing. The sealed round trip before it still passed (3,367 bytes). The JVM tests,
  `BackupEncryptionTest` included, passed in the same run's 8,588 unit tests.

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

## Decided

- Dec 12, 2026: Bandit said yes to the switch and its two stored settings.
