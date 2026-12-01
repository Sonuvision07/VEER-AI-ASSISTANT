# VEER Android release signing

VEER's Android release APK must always be signed with the same private keystore.
Never commit the keystore, its password, or the private key to this repository.

## VEER permanent key generated for this setup

A permanent keystore has been generated for this VEER migration. Download the
`veer-release.jks` file delivered in the setup conversation and keep at least
two secure backups. Do not create a replacement key after configuring it.

- Alias: `veer-release`
- Certificate SHA-256: `7F:67:16:68:85:4E:63:D2:99:8A:39:C8:60:23:E0:29:2B:A5:80:23:B4:3A:BD:FB:B5:16:51:5D:7D:82:36:F9`

Only use the key file generated for this setup. The command below is for reference
only if a new signing identity is deliberately being created in a future migration.

Create a keystore on a trusted computer with Java 17 or newer:

```bash
keytool -genkeypair -v -keystore veer-release.jks -alias veer-release -keyalg RSA -keysize 4096 -validity 10000
```

Keep the keystore and both passwords in a secure backup. Losing this key prevents
future in-place APK updates for installs signed with it. Do not regenerate it for
each release.

## Add GitHub Actions secrets

In the repository, open **Settings → Secrets and variables → Actions → New repository secret**.
Create these four secrets:

- `ANDROID_KEYSTORE_BASE64`: Base64 encoding of the complete `veer-release.jks` file.
- `ANDROID_KEYSTORE_PASSWORD`: the keystore password.
- `ANDROID_KEY_ALIAS`: `veer-release` (or the alias chosen during key creation).
- `ANDROID_KEY_PASSWORD`: the key password.

To produce the Base64 value:

- Linux: `base64 -w 0 veer-release.jks`
- macOS: `base64 < veer-release.jks | tr -d '\n'`
- PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("veer-release.jks"))`

Paste the complete Base64 output into the secret value field. Do not paste passwords
or the Base64 keystore into chat, issues, commits, or workflow logs.

## Build behavior

Every workflow run continues to run tests, lint, and produce a debug artifact.
When all four secrets exist, the same run additionally produces the
`VEER-APK-Release-Signed` artifact. The Gradle build does not fall back to debug
signing for a release build.

## Important migration note

Android only permits an in-place update when the signing certificate matches the
installed app's certificate. The APK supplied for inspection was signed with an
Android debug certificate. The current CI debug APK had a different debug
certificate. A newly generated permanent release key will also be different.
If that supplied APK is the exact app installed on the phone, the first install
of the permanent release build will require a one-time uninstall/reinstall
transition (back up any local app data first). After that transition, preserve
the same keystore for every future update. Do not uninstall the current app until
the signed release APK has been built and verified.
