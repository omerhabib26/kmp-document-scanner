# Google Drive configuration and portable backups

The app can create, share and restore a `.scannerbackup` file without a Google account. Google Drive controls remain unavailable in the default development build because this workspace has no Google Cloud project or OAuth clients yet. No real account or document was used in development tests.

A backup is a ZIP file with `manifest.json` and the original photos. It contains document names, page order and edit recipes. The file is **not encrypted**; choose a destination you trust. The app validates original hashes before restoring, adds missing documents, and keeps existing local edits. Source scans remain in the private app library until the user explicitly exports a backup.

Drive uploads are always manual. They create one visible `.scannerbackup` file in My Drive using the `drive.file` scope. The app can list, download and restore backups it created. It does not automatically sync edits/deletions, delete old Drive files, or run a background worker. A user can also upload an existing backup file using Settings, and restore a transferred file from device storage. The current format limits a source image to 25 MB, a manifest to 2 MB, and a backup to 256 MB.

## What you need to set up

1. Create one Google Cloud project and enable the Google Drive API.
2. Configure Google Auth branding/consent and add test users while the app is in testing.
3. Create Android and iOS OAuth clients in **that same project**. Use the Android package and debug SHA-1 below; for iOS use the bundle ID below.
4. Add the public client identifiers to the local configuration files. No client secret is needed.

Android package: `com.scanner.privateapp`

Debug signing certificate SHA-1:

```
0F:DB:0E:E6:85:4C:B9:A3:72:AC:DD:09:64:CC:74:1B:7D:A0:B5:9D
```

After registering the Android OAuth client, add this flag to the ignored root `local.properties` and rebuild:

```properties
scanner.googleDriveConfigured=true
```

The Android AuthorizationClient uses the app's registered package/SHA-1 pair. A release build needs its own certificate fingerprint registered, including the Play App Signing certificate if used.

iOS bundle ID: `com.scanner.privateapp`. Copy `iosApp/Google.local.xcconfig.example` to the ignored `iosApp/Google.local.xcconfig`. Fill in the iOS client ID and reversed URL scheme, then rebuild:

```xcconfig
GOOGLE_IOS_CLIENT_ID = YOUR_ID.apps.googleusercontent.com
GOOGLE_REVERSED_CLIENT_ID = com.googleusercontent.apps.YOUR_ID
```

The GoogleSignIn package and callback URL handler are wired into the iOS project. These identifiers are public OAuth client identifiers, not secrets.

Once configured, validate connection and consent, uploading and downloading a synthetic backup, restoration from the Files picker on both platforms, interrupted transfers, storage quota errors, revoked grants, and another-device restore. A live Google account or cross-device restore has not yet been tested.

Official references: [Android authorization](https://developer.android.com/identity/authorization), [iOS sign-in](https://developers.google.com/identity/sign-in/ios/start-integrating), [Drive file scope](https://developers.google.com/workspace/drive/api/guides/api-specific-auth).
