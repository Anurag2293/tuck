# Tuck

A minimal Android 11+ notes app. It opens on a blank page with the keyboard ready, and the unfinished draft is always there when you come back.

- **Write.** Type, then tap **Tuck** or pull the page down from its top.
- **Aa.** Opens formatting: bold, italic, strikethrough, bullets, checklist, four heading sizes, code, link, numbers, quote and indent. Typing `- `, `1. `, `[] `, `# ` to `#### `, `> ` or three backticks and a space at the start of a line does the same. Tap a checkbox to tick it. While reading, tap a link to open it.
- **⋯ on a page.** Word count, find and replace, copy, copy as Markdown, share and delete. Tucked notes also get pin, duplicate and the Notion actions.
- **Notes.** Tap the list icon or swipe up on the bottom bar. Tap a note to read or edit it. Hold to select several. The ⋯ menu has go to date, sorting, Notion, appearance (Android 12+) and Trash. Deleted notes stay in Trash for 30 days.

A note holds up to 60,000 characters.

## Sync with Notion

1. Create a dedicated **internal connection** in the [Notion developer portal](https://app.notion.com/developers/connections) with **Read content**, **Insert content** and **Update content**. Create a page for Tuck and give the connection access to that page only.
2. In Notes, open ⋯, tap **Account & Notion** and sign in with the same account as the [web app](web/README.md). If you already connected on the web, the connection is there. Otherwise enter the parent page link and the connection token. Keep the token out of code, chat and logs. Clear the clipboard after pasting.
3. Tap **Open synced notes**.

Without signing in, Tuck is a guest notebook on the phone. Synced notes also open and save without a network. They are kept in a separate database for each account and parent page, and guest notes and drafts do not move into it. **Switch to guest notes** keeps you signed in. **Disconnect Notion** removes the connection for the account on Android and web, but does not revoke the token in Notion.

Notes and the pages directly under that parent then stay the same on both sides. Tuck syncs when it opens, when you leave a note, after you tuck one, and about every hour in the background. **Sync now** is in the ⋯ menu.

- **New and edited.** A page made in Notion arrives with its title as the first line. An edit on the phone changes only the affected blocks in Notion.
- **Changed on both sides.** The note takes Notion's version, and the phone's version becomes a separate note, marked in the list.
- **Deleted.** Deleting a note moves its page to Notion's trash, and the reverse. Restoring works both ways. If a note was edited on the phone and deleted in Notion, the edit wins and gets a new page.
- **View only.** Pages with images, tables, toggles, mentions or anything else Tuck cannot hold can be read on the phone but only edited in Notion.
- **Not kept.** Text color, underline and comments stay in Notion, but are lost on a block that is rewritten from the phone.

A note being edited is left alone until you leave it. If Notion refuses access, the notes list says which permission is missing.

## Storage and delivery

Notes are plain text in private SQLite storage, with formatting kept in a separate column. Android backups are disabled. Clearing app data or uninstalling loses the local copies. The [Convex backend](backend/README.md) keeps the Notion token encrypted and makes the Notion requests, so the token is not stored on the phone.

Each note stores a hash of its page from the last time both sides agreed, which is how Tuck tells who changed what. Notion rounds edit times to the minute, so a recently edited page is read again later. Work waits for a connection and backs off on network errors and rate limits. If a new note's delivery ends without an answer, Tuck looks for it in Notion before sending it again.

Tuck uses the 2026-12-01 Notion API over HTTPS.

## Build and test

Use JDK 21, Gradle 8.14.3 and Android SDK platform 36.1. Set ANDROID_HOME outside the default Homebrew SDK location. Run `./build.sh` to produce a debug APK at `android/app/build/outputs/apk/debug/app-debug.apk`. The editor and sync engine are in `src/`, and sign-in is in `android/`.

The application ID is `dev.anurag.tuck.account`. The build uses the Tuck Clerk development instance, the convex JWT template and the local Android debug signing certificate. Register the fingerprint of any other signing key and its redirect URL, `clerk://dev.anurag.tuck.account.oauth`, in Clerk. Native Google One Tap needs a Google Web client. Email sign-in works without one.

The tests also need platform 35, build-tools 35.0.0 and zip. They build the editor and sync engine as a small separate app without sign-in, signed with a key the script creates under the Android user directory.

With an unlocked English Android 15 emulator, software keyboard enabled, adb on PATH and Python 3 available, run `./test.sh emulator-5584` with your emulator serial. Add a directory to keep screenshots. This installs and clears only the separate test package, which has no internet permission. It checks the document model, database upgrade, editor and two-way sync (against `tests/FakeNotion.java`) on the device, then walks through the UI. It takes about a minute.

The typeface is Hanken Grotesk, under the SIL Open Font License in `licenses/`.
