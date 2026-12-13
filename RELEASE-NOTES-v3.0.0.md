# ReMinMinGuard v3.0.0 — First release

ReMinMinGuard is a community-maintained fork of MinMinGuard Next, preserving its GPL-3.0 ad-blocking engine while continuing compatibility and usability work.

## Highlights

- Settings-provider and URI-grant handling updates for current LSPosed API 93 environments.
- Staged app enable/disable changes. Pressing Apply guides the user through Android App Info so active affected apps can be manually force-stopped before the new settings are committed.
- Cancelling the Apply flow leaves the previous saved configuration unchanged.
- Enabled apps are listed first, with alphabetical/selected sorting preserved within enabled and disabled groups.
- Retains Auto, Blacklist and Whitelist modes, URL filtering, custom ad-class prefixes, and blocking statistics.

## Installation

1. Install the release APK.
2. Enable ReMinMinGuard in LSPosed/Vector and include the Android system framework and ReMinMinGuard package in the module scope.
3. Reboot, open ReMinMinGuard, select a mode, and configure app selections.

This is the first public ReMinMinGuard release. Compatibility may vary across Android versions, ROMs, and Xposed implementations; please report reproducible issues in the repository issue tracker.
