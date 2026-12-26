# Releasing the Android app

**Merging into main is releasing** (since Dec 26, 2026, asked by the owner). Every push to main that changes the app
(`androidApp/`, `sharedLogic/`, the Gradle files) is built, signed and published by GitHub
(`.github/workflows/android-release.yml`), and the phones install it by themselves ("Updates on the phone", below).
A push that changes only docs, the iOS app or scripts releases nothing.

The version is worked out by `scripts/release-version.sh`: today's date, or today's next number after the highest
release (2026.12.26, 2026.12.26.2, ...). Nothing has to be raised by hand; `scripts/bump-version.sh` still sets the
`VERSION` file, and a VERSION higher than every release is the one released. Several merges close together may become one
release, of the last. Local builds read VERSION (versionName and versionCode), unless `-PversionName`/`-PversionCode`
are given, so a build of a branch put on a phone is usually below main's next release, which then replaces it.
`git push origin <commit>:release/2026.11.14.3` releases that version from any commit instead. Binaries go only on the
release, never into git (the 2026.11.14 APK in `releases/` was the last).

GitHub Actions then runs the shared tests, builds the arm64 release APK (R8, compressed native libraries, about
33 MB) signed with the release key, and publishes it as `journal-android.apk` on the GitHub Release `v<version>`, with
its sha256 beside it. It takes about 15 minutes; follow it in the repository's Actions tab. The newest APK is always
at <https://github.com/chencohensolutions/journal-client-kmp/releases/latest/download/journal-android.apk>.

- The branch name is the version. The app and the server share one scheme since Nov 14, 2026: the day it was
  made, `YYYY.MM.DD`, with `.2`, `.3`, ... for a second or third version that day (`release/2026.11.14.2`). It
  becomes `versionName` (shown at the bottom of Settings, under Your server, beside the server's own version), and
  `versionCode` is the date's digits times 100 plus that number (2026.11.14 is 2026111400, 2026.11.14.2 is
  2026111402). A phone installs an APK over the one it has only when the versionCode is higher, so each release
  needs a later date or number. Which app works with which server: `releases/README.md`.
- A published version is never replaced (Nov 19, 2026): pushing the same release branch again fails, so release a
  higher version. (Phones that installed a version never see a rebuild of it as an update anyway.)
- Only arm64 phones (every phone of the last years). Emulators and old 32-bit phones use a debug build.

## Updates on the phone

The release build updates itself (Android; `work/AppUpdates.kt`, its rules in sharedLogic `update/`, copied from the
Talk app). It asks GitHub for the repository's latest release each hour on Wi-Fi, and when the app comes to the screen
(at most every 5 minutes), with nothing about the user or the phone in the question. A release with a higher
versionCode is downloaded by Android's own download service (about 36 MB; it goes on when Journal is closed and
resumes after a lost connection; by itself only on Wi-Fi) and checked: its SHA-256 as GitHub gives it, that it is
Journal, newer, and signed with the same key. It installs when Journal isn't on screen, backing up, freeing up space or casting, else it
tries again some minutes later. A silent notification says "Journal updated to 2026.12.26.2".

- Android asks once per phone: Settings › App updates › "Allow Journal to install updates" (Install unknown apps for
  Journal). Until then a new release is a notification, once per version. After it no tap is needed.
- Google Play Protect may ask about a version Google hasn't seen ("App scan recommended": scan it, or More details ›
  Install without scanning), over whatever is on the screen, also for an update in the background; it did on the
  emulator for the first install of each version (Dec 26, 2026, a test key). A version refused there isn't tried again by itself: a notification, and a tap.
- **Install updates automatically** (Settings › App updates, on): off, a release is only a notification.
- The first version with the updater (Dec 26, 2026) has to be installed by hand over an older one.
- Debug, `profile` and UI lab builds never update themselves (`R.bool.self_update`, true only in `src/release`): they
  are signed with another key.
- A Google Play build would have to leave this out, with its three permissions: Play forbids apps to install their own
  updates.

## The release key (once)

Every published APK must be signed with the same key, or a phone refuses to install it over the one it has. Keep
the keystore and its password somewhere safe (a password manager): losing it means users have to uninstall the app
(and lose its data on the phone) to install the next one. On any machine with a JDK:

```sh
keytool -genkeypair -v -keystore journal-release.jks -alias journal -keyalg RSA -keysize 4096 -validity 36500 \
  -dname "CN=Journal"
base64 -w0 journal-release.jks > journal-release.jks.base64   # macOS: base64 -i journal-release.jks -o journal-release.jks.base64
```

On Windows PowerShell the second line is
`[Convert]::ToBase64String([IO.File]::ReadAllBytes("journal-release.jks")) > journal-release.jks.base64`.

The key the released APKs carry has the certificate SHA-256 `cae3be69…074c`; the workflow refuses to publish an APK
signed with another. Then in the repository's Settings › Environments › `release`, add these secrets:

| Secret | Value |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | the contents of `journal-release.jks.base64` |
| `ANDROID_KEYSTORE_PASSWORD` | the keystore password keytool asked for |
| `ANDROID_KEY_ALIAS` | `journal` |
| `ANDROID_KEY_PASSWORD` | only if you gave the key a different password |

Without them the workflow stops at "Release key" and publishes nothing. With the GitHub CLI, on the machine that has
the key (each reads the secret from a file or asks for it, so nothing is left in the shell's history):

```sh
base64 -i journal-release.jks | gh secret set ANDROID_KEYSTORE_BASE64 --env release
gh secret set ANDROID_KEYSTORE_PASSWORD --env release      # asks for it
gh secret set ANDROID_KEY_ALIAS --env release --body journal
```

**Approving releases.** The job that signs runs in the `release` environment. If "Required reviewers" is ticked there
(Settings › Environments › `release`), every release waits until you press Approve on its run: phones then update after
the approval, not after the merge. For updates that follow main by themselves, leave it unticked. What reaches main then
reaches the phones, so main should only take changes you merged. The workflow's actions are pinned by commit.

The release APK is signed with another key than debug and `profile` builds, so the first time, uninstall the
debug-signed app on a phone before installing a release.

## Locally

`./gradlew :androidApp:assembleRelease -Pabi=arm64-v8a -PversionName=2026.11.14 -PversionCode=2026111400` builds the same APK when
`ANDROID_KEYSTORE_FILE`, `ANDROID_KEYSTORE_PASSWORD` and `ANDROID_KEY_ALIAS` are set; without them the release
build is unsigned. The `profile` build stays debug-signed for measuring on a phone.
