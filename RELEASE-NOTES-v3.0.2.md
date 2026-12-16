# ReMinMinGuard v3.0.2

## What's new

- Add **Automatic (Root)** force-stop. When root access is available, ReMinMinGuard can force-stop each affected application automatically when you apply app-selection changes.
- Keep **Manual (recommended)** as an available method. Choose the method in Settings, and switch between them at any time.
- A successful **Check root access** test automatically selects **Automatic (Root)**.
- Process affected applications sequentially. ReMinMinGuard saves the new configuration only after every required force-stop succeeds.
- When an automatic force-stop fails, retry it, switch to the manual App Info workflow, or cancel Apply. Cancelling preserves the previously saved configuration.
- Improve System Framework status reporting and remove the obsolete status provider.

## Important

Automatic force-stop closes affected applications immediately. Unsaved work in those apps may be lost. Review the confirmation before continuing. Root access is optional; the manual method remains available.

## Installation

1. Install the release APK.
2. Enable ReMinMinGuard in LSPosed / Vector.
3. Select **Android System Framework** and the target applications in module scope. Do not select ReMinMinGuard itself.
4. Reboot, open ReMinMinGuard, and choose Auto, Blacklist, or Whitelist mode.
5. Configure app selections. Use **Settings → Force-stop method** to choose Manual or Automatic (Root). Run **Check root access** and approve the request in your root manager to enable automatic mode.
