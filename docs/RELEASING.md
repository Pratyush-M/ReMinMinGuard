# Release automation

The canonical source repository is [Pratyush-M/ReMinMinGuard](https://github.com/Pratyush-M/ReMinMinGuard). Its tag-triggered GitHub Actions workflow also publishes each production release to the official LSPosed module repository:

[Xposed-Modules-Repo/io.github.reminminguard.app](https://github.com/Xposed-Modules-Repo/io.github.reminminguard.app)

## One-time setup: catalog publishing token

Create a **fine-grained personal access token** in GitHub:

1. Open **Settings → Developer settings → Personal access tokens → Fine-grained tokens**.
2. Generate a token with resource owner **Xposed-Modules-Repo**.
3. Under repository access, select **Only select repositories** and choose `io.github.reminminguard.app`.
4. Grant the repository permission **Contents: Read and write**. The required Metadata read permission is granted automatically.
5. Generate the token. Do not commit it, put it in source code, or share it in chat.

Add it to the source repository:

1. Open [ReMinMinGuard repository secrets](https://github.com/Pratyush-M/ReMinMinGuard/settings/secrets/actions).
2. Choose **New repository secret**.
3. Set the name to `LSPOSED_REPO_TOKEN`.
4. Paste the token as its value and save.

The token is used only by the tag-triggered publishing step. It is not exposed to pull-request builds. If GitHub says the organization must approve the token, ask an organization owner to approve the fine-grained token.

## Release process

For each new production release:

1. Update `versionCode` and `versionName` in `app/build.gradle`.
2. Update `CHANGELOG.md` and add `RELEASE-NOTES-vX.Y.Z.md`.
3. Build and test the release candidate, including the signed Release APK on a device.
4. Merge the release changes into `master`.
5. Create and push the source tag `vX.Y.Z` from the matching `master` commit.

Example:

```powershell
git switch master
git pull --ff-only origin master
git tag -a v4.0.2 -m "ReMinMinGuard v4.0.2"
git push origin v4.0.2
```

The workflow then:

- Builds the signed Release APK using the canonical release keystore secrets.
- Publishes the normal `vX.Y.Z` release and checksum in this repository.
- Synchronizes `README.md` and `SUMMARY.md` to the catalog repository (rewriting local image and license links to point back to this source repository).
- Publishes the exact same APK and checksum to the catalog repository using the required `versionCode-versionName` release tag, such as `400102-4.0.2`.
- Uses the corresponding `RELEASE-NOTES-vX.Y.Z.md` as the catalog release description.

No second APK build or manual catalog release is needed. Documentation files are synchronized on each production tag, so update them in this source repository when their content changes.

## Manual recovery

If catalog publishing fails after the canonical release succeeds, open the failed workflow run and use **Re-run failed jobs** after correcting the cause (for example, adding or refreshing `LSPOSED_REPO_TOKEN`). The catalog release operation is designed to update an already-created catalog release on a rerun.

Do not edit only an APK asset in the catalog release page. The repository maintainers warn that asset-only changes may not trigger their release-tag automation. Publish through the source tag workflow instead.
