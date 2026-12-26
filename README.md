# Tuck

An Android 11+ plain-text inbox. Tuck opens to a timestamped page with the keyboard ready. The current draft reopens automatically.

- **Back pocket** — Type a note and tap **Tuck away**, or swipe down on the page while at the top. A gesture that starts farther down a long note only scrolls. Notes stay on the device unless you set up Notion.
- **Daybook** — Tap the count beside **today** or swipe up from the pocket. Select a day to see timestamped entries and delivery status. Use the arrows to change weeks or tap the month to return to today. Tap a note for its full text. Tap the draft preview or **Back to writing** to resume.

## Connect Notion

1. Create a dedicated **internal connection** in the [Notion developer portal](https://app.notion.com/integrations). Grant **Insert Content** only. Create a regular empty page for Tuck in the same workspace and grant the connection access to that page. Avoid granting access to unrelated content.
2. In Tuck, tap **Notion** and enter the parent page link and internal connection token. Keep the token out of code, chat and logs. Clear the clipboard after pasting.
3. Save the settings. The next **Tuck away** queues a new subpage. Access is checked on delivery. Open **Daybook** to check the result. Earlier local notes stay local until you open one and choose **Send**.

The first 80 characters of the first nonblank line become the title. The complete text stays in the body. Each delivery is a new page. There is no import, remote editing or two-way reconciliation. The editor accepts 60,000 UTF-16 units per note.

Android Keystore protects the AES-GCM key for the token. The app keeps drafts and history in private SQLite storage, with Android backups disabled. Local notes have no extra app-level encryption. Clearing app data or uninstalling loses local copies. Disconnect deletes the stored credential. An in-flight request can still finish. Revoke a compromised credential in Notion.

Tuck requests a local save within 80 ms of typing and on pause. Wait for **Draft saved** before force-stopping. A saved note is kept locally even after successful delivery. JobScheduler waits for connectivity and backs off on DNS failures, refused connections and HTTP 429. Reopening the app schedules pending work again. If delivery is uncertain, check the destination before manually resending. A changed destination requires a manual send for earlier queued notes. Authentication failures require checking settings and resending from history.

See [Notion authorization](https://developers.notion.com/guides/authorization/overview) and [Create a page](https://developers.notion.com/reference/post-page). Tuck uses the 2026-12-01 API directly over HTTPS.

## Build and test

Use JDK 21, Android SDK platform 35, build-tools 35.0.0 and zip. Set ANDROID_HOME outside the default Homebrew SDK location. Run `./build.sh` to produce a signed debug APK at `build/app/tuck.apk`. The script creates a local development signing key under the Android user directory. Keep it to install updates over this build.

With an unlocked English Android 15 emulator, software keyboard enabled, adb on PATH and Python 3 available, run `./test.sh emulator-5584` with your emulator serial. This installs and clears only the separate test package. The test manifest omits internet permission. Tests use an injected transport, temporary test credentials, real Android Keystore and SQLite, followed by a UI smoke test.
