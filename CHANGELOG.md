# Changelog

## v4.0.3 — Security hardening

- Verify the installed ReMinMinGuard APK's current signing certificate against a SHA-256 fingerprint embedded in the release Zygisk companion before loading any Java bridge code into target processes.
- Derive the trusted certificate fingerprint from the configured release keystore during CI builds; fail closed when a release fingerprint is unavailable or mismatched.
- Separate debug builds under the `.debug` application ID and prevent debug builds from installing or validating the production Zygisk companion.
- Exclude Android core/system UIDs, persistent processes, SystemUI, telephony-critical packages, and launcher/home activities from automatic bulk force-stop operations.
- Split debug builds, signed releases, and LSPosed catalog publishing into jobs with least-privilege token permissions and separate protected GitHub Environments.
- Pin GitHub Actions dependencies to immutable commit SHAs and refuse to overwrite existing catalog APK/checksum assets during recovery runs.

## v4.0.2 — Provider authority and statistics security

- Replace stale pre-v4 provider addresses in runtime bridges with a shared provider contract derived from the installed application ID.
- Restore per-app block-count and ad-network reporting, and custom activity/view prefix retrieval for the `io.github.reminminguard.app` package identity.
- Authenticate statistics writes against the Binder caller's package and UID.
- Require an active ReMinMinGuard settings URI grant and bind each statistics write to the caller's own package, preventing unauthorized submissions and cross-package statistics spoofing.

## v4.0.1 — GitHub namespace migration

- Change the Android application ID to `io.github.reminminguard.app` for LSPosed repository namespace verification.
- Update app provider authorities and native Zygisk identity/settings lookup to use the new application ID.
- Keep Java/libxposed class names and LSPlant bridge class names stable.
- Document the one-time package migration from the original v4.0.0 installation, including configuration export/import and root permission re-grant.

## v4.0.0 — Modern API 102 and selective Zygisk runtime

- Migrate the System Framework integration to modern libxposed API 102.
- Restrict LSPosed scope to **System Framework only**; target applications no longer need individual LSPosed scope entries.
- Add an embedded Zygisk companion with LSPlant for selective application-process hooking based on Auto, Blacklist, and Whitelist policy.
- Install and verify the companion from the app through the detected KernelSU, APatch, or Magisk module installer.
- Make root access and one compatible, enabled Zygisk provider mandatory prerequisites, with a guided first-run setup and post-reboot verification.
- Remove the legacy per-target Xposed scope workflow and manual force-stop option.
- Retain supported API-based ad blocking, ad-view handling, URL filtering, custom class-prefix rules, and per-app blocking statistics.
- Set Android 8.0 (API 26) as the minimum supported installation level; include native companion libraries for arm64-v8a and armeabi-v7a.

## v3.0.2 — Automatic root force-stop

- Add a configurable force-stop method: Manual (recommended) or Automatic (Root).
- Automatically select Automatic (Root) after a successful root-access check, while allowing users to change the method in Settings.
- Force-stop affected applications sequentially when applying app-selection changes. Do not save the new configuration unless all required force-stops succeed.
- Provide retry, manual fallback, and cancel options when an automatic force-stop fails.
- Improve boot-scoped System Framework status reporting and remove the obsolete status provider.

## v3.0.1 — Framework status and root checks

- Fix framework status reporting so the UI reflects successful ReMinMinGuard initialization in Android System Framework without requiring the ReMinMinGuard app itself in LSPosed scope.
- Replace root-manager package/path guesses with an explicit `su -c id` availability check initiated by the user.
- Add clear root states: not checked, checking, available, permission denied, unavailable, and check failed.
- Restrict the default Xposed scope metadata to Android System Framework.
- Update installation instructions and LSPosed scope documentation.

## v3.0.0 — First ReMinMinGuard release

- Community-maintained fork of MinMinGuard Next with the upstream GPL-3.0 ad-blocking engine.
- Updated settings-provider and URI-grant handling for current LSPosed API 93 environments.
- Added staged application-selection changes. Applying changes guides users through Android App Info so active affected applications can be manually force-stopped before the new settings are committed.
- App lists now keep enabled applications at the top while preserving the selected sort order within enabled and disabled groups.
- Retained Auto, Blacklist and Whitelist modes, URL filtering, custom class-prefix rules, and blocking statistics.
