# Tuck Account

This Android 11+ variant uses the native Tuck editor and SQLite sync engine from the parent directory. Its application ID is `dev.anurag.tuck.account`. Installing it leaves the original Tuck application and its local data alone.

## Use

1. Start writing immediately in the guest notebook, or choose **All notes → More → Account & Notion**. Sign in with the same Clerk account as the web app.
2. If the original Tuck app (0.4.1 or newer) is already connected, choose **Use connection from Tuck** and verify the email on the confirmation screen. **Share connection** keeps the original app connected and stores a second encrypted copy for your account in Convex. Otherwise, connect a dedicated Notion integration on either device. Share only the chosen parent page with the integration. If you already connected from the web, tap **Refresh connection**.
3. Choose **Open synced notes**. This selects a separate local database for the account and parent page. Guest notes and drafts stay separate. Notes already synced from the original Android app arrive through Notion. No local databases are imported.
4. **Switch to guest notes** keeps the Clerk session. **Sign out** ends the session and returns to the guest notebook. Signed-in notebooks remain cached on this device. **Disconnect Notion** removes the shared connection for this account on Android and web. It does not revoke the original integration or change the original app's independent connection.

## Build

Use JDK 21, Gradle 8.14.3 and Android SDK platform 36.1. Point ANDROID_HOME at the SDK or set sdk.dir in local.properties. Run `gradle :app:assembleDebug` from this directory. The output is app/build/outputs/apk/debug/app-debug.apk.

This build uses the Tuck Clerk development instance. The registered app uses the local Android debug signing certificate. Register the fingerprint for any other signing key and its redirect URL in Clerk. The current SDK uses `clerk://dev.anurag.tuck.account.oauth`. The app requests the convex JWT template. Configure a Google Web client for native Google One Tap. Email sign-in works without that client.

The import uses an explicit Android activity result. Both apps verify the peer package and SHA-256 signing certificate in TransferActivity.java. If either signing key changes, update the corresponding certificate pin in the other app before building.
