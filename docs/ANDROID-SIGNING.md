# Android signing key

APKs built by GitHub Actions are signed with one fixed key so updates install over the old app.

Repository secrets (Settings -> Secrets and variables -> Actions):

| Name | Value |
|---|---|
| `VEER_KEYSTORE_BASE64` | The PKCS12 keystore, base64 encoded. Key alias: `veer` |
| `VEER_KEYSTORE_PASSWORD` | Password used for both the keystore and the key |

Without these secrets the build still works but uses a temporary key.

Keep a private backup of both values. Never commit them: anyone who has them can sign an APK
that installs as an update to this app. If they are lost, a new key is needed and the app must be
uninstalled once.

This key is for personal installs of the debug APK. A Play Store release needs its own release signing setup.
