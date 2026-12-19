# Project Agent Guidelines (Iron for Pebble)

This repository is public (and forked by third parties). Follow these project rules in every session.

## 1. Release & `CHANGELOG.md` Maintenance

- Whenever bumping the version of the **Android companion app** (`composeApp/build.gradle.kts`: `versionName` / `versionCode`) or releasing a new **Pebble watchapp** version, follow the `release-changelog` skill (`.agents/skills/release-changelog/SKILL.md`):
  - Diff commits since the previous version bump (including the Pebble watchapp workspace if present), separate user-facing changes from hidden/experimental/internal changes, and **always consult the user before writing `CHANGELOG.md`** so hidden features are never published accidentally.
  - After approval, update `CHANGELOG.md` and also generate ready-to-paste release notes for **Google Play** (EN & JA, strictly ≤ 500 characters each) and **Pebble Appstore** (EN + JA) when applicable.
- Keep `CHANGELOG.md` strictly separated into two chronological sections (newest first):
  - First half: `## 🇺🇸 English Release Notes`
  - Second half: `## 🇯🇵 日本語 バージョンアップ履歴`
- Do **not** merge multiple releases into a single date heading. Add one entry per individual release at the top of **both** language sections using:
  - `### YYYY-MM-DD — 🤖 Android vX.Y.Z`
  - `### YYYY-MM-DD — ⌚ Watch vX.Y.Z`
- Keep the single top-level `# ...` title on line 1 (the sync workflow strips line 1 to avoid duplicating the external page title).
- Pushing changes to `CHANGELOG.md` on `master` automatically triggers `.github/workflows/sync-changelog-to-wp.yml` to update the public release notes page. All endpoint URLs, page IDs, and credentials are stored in GitHub Secrets—never hardcode them in repository files.

## 2. Security & Public Repository Hygiene

- Never commit secrets, API keys, WordPress credentials, Google Apps Script (GAS) source/IDs, or personal account identifiers to this public repository.
- Any user-supplied credentials for optional third-party integrations (BYOK) must be stored encrypted on-device (Android Keystore) and must never appear in release HTTP logs (mask/exclude `Authorization` headers).

## 3. Core Architecture Constraints

- **Health Connect:** Keep Health Connect strictly **write-only**. Do not add read permissions or read existing user data from Health Connect.
- **No Developer Backend:** Iron operates without developer-hosted servers. External platform integrations (e.g., Intervals.icu) follow a BYOK model, disabled by default, transmitting directly from the user's device over HTTPS only when explicitly configured.
