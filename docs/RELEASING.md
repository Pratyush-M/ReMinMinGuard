# Release automation

The canonical source repository is [Pratyush-M/ReMinMinGuard](https://github.com/Pratyush-M/ReMinMinGuard). Its tag-triggered GitHub Actions workflow also publishes each production release to the official LSPosed module repository:

[Xposed-Modules-Repo/io.github.reminminguard.app](https://github.com/Xposed-Modules-Repo/io.github.reminminguard.app)

## One-time setup: protected release environments

The workflow separates build permissions and release credentials. Create these two GitHub Environments under **Settings → Environments**.

### `android-release-signing`

Add the existing Android signing secrets as **environment secrets**:

- `KEYSTORE_BASE64`
- `KEYSTORE_PASS`
- `KEY_PASS`
- `KEY_ALIAS`

Configure deployment branches/tags to allow only `master` and release tags matching `v*`. Do not copy these credentials back to ordinary repository Actions secrets after migration.

The workflow derives the release certificate's SHA-256 fingerprint from this keystore and compiles it into the native Zygisk companion. The fingerprint is public metadata; the keystore and passwords remain secret.

### `lsposed-publishing`

Add one environment secret:

- `LSPOSED_REPO_TOKEN`

This is the classic GitHub PAT with `public_repo` scope that has write access to `Xposed-Modules-Repo/io.github.reminminguard.app`. It is only exposed to the dedicated catalog-publishing job.

Configure this environment to allow only `master` and release tags matching `v*`. Do not store the token in ordinary repository Actions secrets.

### Protect release tags

Create a repository tag ruleset for `v*` and restrict tag creation/update/deletion to trusted maintainers. Protect `master` with pull-request review and required CI checks so a branch change cannot silently alter release automation.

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
git tag -a v4.0.3 -m "ReMinMinGuard v4.0.3"
git push origin v4.0.3
```

The workflow then:

- Builds the signed Release APK in a protected read-only job with only the Android signing environment.
- Publishes the normal `vX.Y.Z` release and checksum in this repository.
- Synchronizes `README.md` and `SUMMARY.md` to the catalog repository.
- Publishes the exact same APK and checksum to the catalog repository using the required `versionCode-versionName` release tag, such as `400301-4.0.3`.
- Gives the LSPosed token only to the separate catalog-publishing job.

No second APK build or manual catalog release is needed.

## Manual recovery

If catalog publishing fails after the canonical release succeeds, open the failed workflow run and use **Re-run failed jobs** after correcting the cause (for example, refreshing the environment's `LSPOSED_REPO_TOKEN`). The catalog release operation checks existing asset digests and never overwrites an existing APK or checksum automatically. If an existing asset has a different digest, reconcile it manually before retrying.

Do not edit only an APK asset in the catalog release page. Publish through the source tag workflow instead.
