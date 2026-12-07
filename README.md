# Mod Update Notifier

A client-side NeoForge mod that checks installed mod JARs for updates on Modrinth, CurseForge, and GitHub.

## Requirements

- Minecraft 1.21.1
- NeoForge 21.1 or later for Minecraft 1.21.1

## Usage

Open **Mod Updates** on the title screen to check for updates and view the results. Enable automatic checks in the menu to receive a notification when updates are found at startup.

CurseForge checks require an API key. Enter your key in the menu; it is saved locally in plain text in `config/mod-update-notifier.properties`. Modrinth and GitHub checks do not require a key.

## How matching works

- **Modrinth:** Identifies installed files by SHA-1 and looks for newer NeoForge 1.21.1 versions.
- **CurseForge:** Identifies installed files by fingerprint and checks for newer files when an API key is provided.
- **GitHub:** Checks repositories listed in a mod's NeoForge metadata. The installed version must match a release tag, and newer releases must include a JAR named for NeoForge and 1.21.1.

Not every mod can be identified, and network errors or service rate limits can prevent checks. The results report unidentified mods and request errors. Updates for other mods are reported but not installed.

## Updating Notifier

Press **Update Notifier** to download a newer stable GitHub release. Close Minecraft after the download finishes and wait for the replacement to complete before starting it again. The old JAR is backed up in `config/notifier-update`. The updater writes a log there if replacement fails. The installed version must have a matching GitHub release tag; newer releases must have exactly one JAR asset whose name includes `neoforge` and `1.21.1`, and its mod metadata must identify the same mod and release version. GitHub release downloads are trusted; no independent signature is checked.