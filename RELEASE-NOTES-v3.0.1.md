# ReMinMinGuard v3.0.1

## Improvements

- Fix framework status reporting so the UI reflects successful ReMinMinGuard initialization in Android System Framework without requiring the ReMinMinGuard app itself in LSPosed scope.
- Replace root-manager package/path guesses with an explicit `su -c id` availability check initiated by the user.
- Add clear root states: not checked, checking, available, permission denied, unavailable, and check failed.
- Restrict the default Xposed scope metadata to Android System Framework.
- Update installation instructions and add the LSPosed scope screenshot. The Blacklist screenshot will be refreshed after verifying the corrected runtime status display.

## Installation

1. Install the release APK.
2. Enable ReMinMinGuard in LSPosed / Vector.
3. Select **Android System Framework** and the target applications in module scope. Do not select ReMinMinGuard itself.
4. Reboot, open ReMinMinGuard, choose a mode, and configure app selections.

Root is optional. Without root, use the existing manual App Info force-stop workflow when applying app-selection changes. The **Check root access** button only tests whether root command execution is available; it does not force-stop applications.
