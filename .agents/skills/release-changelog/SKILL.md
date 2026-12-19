---
name: release-changelog
description: >-
  Interactive release-notes workflow for Iron (Android companion app and Pebble watchapp).
  Extracts git diffs since the previous version bump, separates public changes from hidden/internal
  changes for user approval, updates CHANGELOG.md (which auto-syncs to the public page), and
  outputs ready-to-paste release notes for Google Play (<=500 chars EN/JA) and Pebble Appstore.
---

# Release Notes & Changelog Workflow

Follow this procedure whenever preparing a new release, bumping a version, or updating `CHANGELOG.md`.

## Step 1: Collect Changes Since the Last Release

1. **Android repository (`composeApp/build.gradle.kts`):**
   - Identify the previous version bump commit touching `composeApp/build.gradle.kts`.
   - Inspect commits and changed files from that commit to `HEAD`.
2. **Pebble watchapp repository (if available in the workspace):**
   - Check whether the Pebble watchapp repo is also mounted in the workspace and has unreleased commits or a new version since the last watch release recorded in `CHANGELOG.md`.
   - If the watchapp repo is not mounted, ask the user whether a Pebble watchapp release is also part of this release.

## Step 2: Classify & Consult the User (Mandatory Gate)

**Never** edit `CHANGELOG.md` or push without getting explicit user approval on what to include.

Present the extracted changes grouped into two lists:

1. **Proposed Public Release Notes (Draft EN / JA):**
   - User-facing new features, UX improvements, and notable bug fixes.
   - Community contributor credits (e.g., `Thanks @username!`) when applicable.
2. **Excluded / Needs-Confirmation Items:**
   - Hidden features, easter eggs, experimental toggles, or unreleased work-in-progress features.
   - Internal refactoring, build/CI tweaks, or test-only changes.
   - Explicitly ask the user which (if any) of these should be included or kept hidden, and confirm the target version number(s) and release date(s).

## Step 3: Update `CHANGELOG.md`

Once the user approves the final items:

- Add one heading per individual release at the top of **both** sections in `CHANGELOG.md` (do not merge multiple releases into one date heading):
  - Under `## 🇺🇸 English Release Notes`
  - Under `## 🇯🇵 日本語 バージョンアップ履歴`
- Heading format:
  - `### YYYY-MM-DD — 🤖 Android vX.Y.Z`
  - `### YYYY-MM-DD — ⌚ Watch vX.Y.Z`
- Keep line 1 as the single `# ...` H1 title (the WordPress sync workflow strips line 1).

## Step 4: Generate Store Release Notes (Ready to Copy-Paste)

In the same response (or right after updating `CHANGELOG.md`), output store-ready copy-paste blocks for the approved changes:

1. **Google Play Console ("What's new")** — when an Android version is being released:
   - **`en-US` block** (strictly **≤ 500 characters**, include character count check)
   - **`ja-JP` block** (strictly **≤ 500 characters**, include character count check)
2. **Pebble Appstore Changelog** — when a Watch version is being released:
   - Combined **English + Japanese** block ready to paste into the Pebble Appstore release form.

## Step 5: Commit & Push (With User Approval)

- Only commit and push to `master` when the user confirms.
- Pushing `CHANGELOG.md` to `master` triggers `.github/workflows/sync-changelog-to-wp.yml` to update the public release notes page automatically.
