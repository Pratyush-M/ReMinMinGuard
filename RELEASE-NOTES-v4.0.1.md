# ReMinMinGuard v4.0.1

This release introduces the GitHub-based Android application ID required for the LSPosed Module Repository namespace policy.

## Package identity

- New application ID: `io.github.reminminguard.app`
- Version name: `4.0.1`
- Version code: `400101`
- Java/libxposed entry-point and LSPlant bridge class names remain unchanged.

## Important upgrade note

This package ID differs from the original v4.0.0 application ID. Android treats it as a separate app, so this release cannot update the old package in place.

Before installing v4.0.1, export your configuration from the original app using **Settings → Export configuration**, uninstall the original app, install this APK, complete the mandatory root/Zygisk setup and reboot verification, then restore the configuration using **Settings → Import configuration**. Root permission must be granted again to the new application ID. App-local statistics and other private app data are not migrated automatically.

The embedded Zygisk companion keeps the same root-manager module ID and is updated by the new app during its guided setup.

## Runtime and functionality

The underlying v4.0.0 runtime is unchanged: modern libxposed API 102 integration in System Framework only, with selective application-process hooking through the embedded Zygisk/LSPlant companion.

## Installation requirements

- Android 8.0 (API 26) or newer.
- KernelSU, APatch, or Magisk with working root access and supported module installation.
- One compatible, enabled Zygisk provider.
- A compatible libxposed API 102 runtime with ReMinMinGuard scoped to **System Framework only**.

See the [README installation guide](https://github.com/Pratyush-M/ReMinMinGuard#installation) for full setup and troubleshooting instructions.
