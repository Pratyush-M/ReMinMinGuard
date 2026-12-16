# Changelog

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
