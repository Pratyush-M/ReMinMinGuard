# ReMinMinGuard v4.0.3

This release focuses on native runtime trust, safe app-process management, and release pipeline security.

## Native runtime trust

- Verify the installed ReMinMinGuard APK's current signing certificate against a SHA-256 fingerprint embedded in the release Zygisk companion before any module Java bridge is loaded into a target application process.
- Derive the trusted fingerprint from the production release keystore during CI, so the trust value cannot be replaced by a same-package APK without the official signing key.
- Reject missing, malformed, multiple-signer, or mismatched signing identities and fail closed.

## Debug build isolation

- Give debug builds the separate application ID `io.github.reminminguard.app.debug`.
- Stop shipping the shared repository debug keystore.
- Prevent debug builds from installing or claiming the production Zygisk companion.

## Process safety

- Exclude core Android UIDs, persistent processes, SystemUI, telephony-critical packages and installed HOME/launcher handlers from automatic bulk force-stop operations.

## Release pipeline hardening

- Separate read-only debug builds, signed releases and LSPosed catalog publishing into distinct jobs.
- Move signing credentials and the LSPosed publishing token into separate protected GitHub Environments.
- Pin third-party GitHub Actions to immutable commit SHAs.
- Validate the Gradle wrapper and its distribution checksum.
- Refuse to overwrite already-published catalog APK/checksum assets during recovery runs.

## Upgrade notes

- The Android application ID remains `io.github.reminminguard.app`; v4.0.3 updates v4.0.2 in place.
- After updating, reinstall/refresh the ReMinMinGuard Zygisk companion from the app and reboot. The v4.0.3 companion contains the native release-certificate pin and will reject untrusted ReMinMinGuard APK signatures.
- Debug builds use `io.github.reminminguard.app.debug` and cannot install or replace the production companion.

## Compatibility

- Android 8.0 (API 26) or newer.
- KernelSU, APatch, or Magisk with working root access and supported module installation.
- One compatible, enabled Zygisk provider.
- A compatible libxposed API 102 runtime with ReMinMinGuard scoped to **System Framework only**.
