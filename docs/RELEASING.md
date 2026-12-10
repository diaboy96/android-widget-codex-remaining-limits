# Releasing (GitHub Releases + Google Play)

Both channels ship **the same app ID (`app.codexusage`), the same version codes and the same
signing certificate**, so users can switch between a GitHub APK and the Play Store version and
update in either direction without uninstalling or losing data.

| Key | File (outside the repo) | Used for |
|---|---|---|
| App signing key | `~/.config/codexusage-signing/app-signing.p12` | Signs the GitHub APK; uploaded (encrypted) to Play App Signing, which signs the Play APKs with it |
| Upload key | `~/.config/codexusage-signing/upload.p12` | Signs the AAB you upload to Play; Google can reset it if lost |

Both keys: RSA 4096, valid 100 years, PKCS12. The directory can be changed with
`CODEXUSAGE_SIGNING_DIR`; the scripts refuse to use a directory inside the repository.
Passwords are never written to disk by the scripts.

## One-time setup

### 1. Create the keys

```bash
scripts/release/create-signing-keys.sh
```

Use two different, long passwords and store them in a password manager. Then **back up both
`.p12` files** to two safe offline places. Losing the app signing key means GitHub users can
never update again.

### 2. Configure Google Play App Signing with your own key

In Play Console → your app → **Test and release → App integrity → App signing**
(for a new app this appears when you create the first release):

1. Choose **Use a different app signing key** (not the Google-generated key).
2. Choose **Export and upload a key from Java keystore**.
3. Download **PEPK** (`pepk.jar`) and the **encryption public key** (`encryption_public_key.pem`)
   offered on that page.
4. Run:

   ```bash
   scripts/release/export-app-key-for-play.sh ~/Downloads/pepk.jar ~/Downloads/encryption_public_key.pem
   ```

   PEPK asks for the app signing key password and writes
   `~/.config/codexusage-signing/app-signing-key-for-play.zip` (encrypted for Google).
5. Upload that zip in Play Console.
6. When asked for the **upload key certificate**, upload
   `~/.config/codexusage-signing/upload_certificate.pem`.
7. Save. Play Console then shows the app signing key certificate fingerprint; it must match the
   `APK signed with app signing key SHA-256` line printed by the build script.

The app signing key choice is permanent for the app; do it before the first upload.

## Every release

1. Bump the version in `app/build.gradle.kts` (same values for both channels):
   `versionCode` +1 (must always increase) and `versionName` (e.g. `1.0.1`).
2. Build and verify:

   ```bash
   scripts/release/build-release.sh
   ```

   It asks for both passwords and produces:
   * `dist/UsageWidgetForCodex-<version>.apk`: upload to GitHub Releases
   * `dist/UsageWidgetForCodex-<version>.aab`: upload to Play Console
   * `dist/SHA256SUMS-<version>.txt`: checksums for the GitHub release

   The script fails if either file is signed with the wrong key or the version code is unexpected.
3. **Play:** Play Console → Test and release → (closed testing or production) → Create release →
   upload the `.aab` → add release notes → review and roll out.
4. **GitHub:** create a release with tag `v<version>` and attach the `.apk` and the checksum file:

   ```bash
   gh release create v1.0.0 dist/UsageWidgetForCodex-1.0.0.apk dist/SHA256SUMS-1.0.0.txt --title "1.0.0" --notes-file RELEASE_NOTES.md
   ```

Publish the same `versionCode` on both channels. Never publish a higher version code on one
channel than you intend to ship on the other, or the other channel cannot update.

## Notes

* Installs signed with a different key (e.g. a debug build) cannot be updated by release builds;
  uninstall those once before installing the first release.
* Lost upload key: Play Console → App integrity → request an upload key reset. Lost app signing
  key: GitHub updates are no longer possible (Play keeps working, Google holds a copy).
