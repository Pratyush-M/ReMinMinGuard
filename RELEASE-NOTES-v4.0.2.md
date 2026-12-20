# ReMinMinGuard v4.0.2

This is a maintenance and security release for the v4.0.1 package identity.

## Provider authority migration

- Replace stale pre-v4 provider URIs in runtime bridges with a shared provider contract derived from the installed application ID, `io.github.reminminguard.app`.
- Restore per-app block-count and ad-network statistics reporting.
- Restore retrieval of custom activity and view blocking prefixes through the correct settings provider authority.

## Provider security hardening

- Authenticate statistics submissions against the actual Binder caller package and UID.
- Require an active ReMinMinGuard settings URI grant before accepting a statistics update.
- Ensure the package named in a statistics update matches the authenticated calling application. This prevents an authorized app from writing statistics for another app.
- Reject malformed or unauthorized statistics requests.

## Upgrade notes

- The application ID remains `io.github.reminminguard.app`; v4.0.2 installs as an in-place update over v4.0.1.
- Existing app configuration and the embedded Zygisk companion installation are retained.
- Restart affected target applications after updating so their runtime bridges reload the corrected provider contract. A device reboot is recommended if you want to refresh all hooked processes at once.

## Compatibility

- Android 8.0 (API 26) or newer.
- KernelSU, APatch, or Magisk with working root access and supported module installation.
- One compatible, enabled Zygisk provider.
- A compatible libxposed API 102 runtime with ReMinMinGuard scoped to **System Framework only**.

See the [README installation guide](https://github.com/Pratyush-M/ReMinMinGuard#installation) for setup and troubleshooting instructions.
