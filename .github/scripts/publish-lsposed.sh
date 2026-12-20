#!/usr/bin/env bash
# Publish the already-built, signed APK to the official LSPosed module repository.
# Invoked only for pushed v* tags after the canonical GitHub Release is published.
set -euo pipefail

: "${GH_TOKEN:?Missing LSPOSED_REPO_TOKEN. Add it as a repository Actions secret.}"
: "${GITHUB_REF_NAME:?GITHUB_REF_NAME is required.}"
SOURCE_TAG="${SOURCE_RELEASE_TAG:-$GITHUB_REF_NAME}"

CATALOG_REPO="Xposed-Modules-Repo/io.github.reminminguard.app"
EXPECTED_APP_ID="io.github.reminminguard.app"

VERSION_DATA="$(python3 - <<'PY'
import re
from pathlib import Path

text = Path("app/build.gradle").read_text(encoding="utf-8")

def required(pattern: str, label: str) -> str:
    match = re.search(pattern, text, re.MULTILINE)
    if not match:
        raise SystemExit(f"::error::Could not read {label} from app/build.gradle")
    return match.group(1)

app_id = required(r'^\s*applicationId\s+"([^"]+)"', "applicationId")
version_code = required(r'^\s*versionCode\s+(\d+)', "versionCode")
version_name = required(r'^\s*versionName\s+"([^"]+)"', "versionName")
print(f"{app_id}\t{version_code}\t{version_name}")
PY
)"

IFS=$'\t' read -r APP_ID VERSION_CODE VERSION_NAME <<< "$VERSION_DATA"

if [[ "$APP_ID" != "$EXPECTED_APP_ID" ]]; then
  echo "::error::Unexpected applicationId '$APP_ID'. Expected '$EXPECTED_APP_ID'. Refusing to publish to the LSPosed catalog."
  exit 1
fi

if [[ "$SOURCE_TAG" != "v$VERSION_NAME" ]]; then
  echo "::error::Source release tag '$SOURCE_TAG' does not match Gradle versionName '$VERSION_NAME'. Expected v$VERSION_NAME."
  exit 1
fi

CATALOG_TAG="${VERSION_CODE}-${VERSION_NAME}"
APK_NAME="ReMinMinGuard-${SOURCE_TAG}.apk"
APK_PATH="dist/${APK_NAME}"
CHECKSUM_PATH="dist/SHA256SUMS.txt"
NOTES_PATH="RELEASE-NOTES-${SOURCE_TAG}.md"

for file in "$APK_PATH" "$CHECKSUM_PATH" "$NOTES_PATH" "SUMMARY.md" "README.md"; do
  if [[ ! -s "$file" ]]; then
    echo "::error::Required release input is missing or empty: $file"
    exit 1
  fi
done

(
  cd dist
  sha256sum --check SHA256SUMS.txt
)

echo "Publishing source release $SOURCE_TAG ($APK_NAME) as $CATALOG_TAG to $CATALOG_REPO"

# Keep the catalog README and SUMMARY in sync with the source repository.
# Rewrite local image/license links because the catalog repository contains docs only,
# not the source repository's image directory or LICENSE file.
gh auth setup-git
CATALOG_DIR="$RUNNER_TEMP/reminminguard-lsposed-catalog"
rm -rf "$CATALOG_DIR"
gh repo clone "$CATALOG_REPO" "$CATALOG_DIR"

python3 - "$CATALOG_DIR/README.md" <<'PY'
import sys
from pathlib import Path

source = Path("README.md").read_text(encoding="utf-8")
source_repo = "https://github.com/Pratyush-M/ReMinMinGuard"
raw_images = "https://raw.githubusercontent.com/Pratyush-M/ReMinMinGuard/master/images/"

source = source.replace('src="images/', f'src="{raw_images}')
source = source.replace('href="LICENSE"', f'href="{source_repo}/blob/master/LICENSE"')
source = source.replace('](LICENSE)', f']({source_repo}/blob/master/LICENSE)')
source = source.replace('](images/', f']({raw_images}')

Path(sys.argv[1]).write_text(source, encoding="utf-8")
PY

cp SUMMARY.md "$CATALOG_DIR/SUMMARY.md"

(
  cd "$CATALOG_DIR"
  git config user.name "github-actions[bot]"
  git config user.email "41898282+github-actions[bot]@users.noreply.github.com"
  git add README.md SUMMARY.md
  if git diff --cached --quiet; then
    echo "Catalog README.md and SUMMARY.md are already up to date."
  else
    git commit -m "docs: sync ReMinMinGuard listing for $VERSION_NAME"
    git push origin HEAD:main
  fi
)

# Create the catalog release with its required versionCode-versionName tag.
# The same signed APK bytes used in the canonical release are uploaded here.
if gh release view "$CATALOG_TAG" --repo "$CATALOG_REPO" >/dev/null 2>&1; then
  echo "Catalog release $CATALOG_TAG already exists; updating its notes and assets for a safe workflow rerun."
  gh release edit "$CATALOG_TAG" --repo "$CATALOG_REPO" \
    --title "$VERSION_NAME" \
    --notes-file "$NOTES_PATH"

  # Never overwrite an existing published APK or checksum during a recovery run.
  for asset_path in "$APK_PATH" "$CHECKSUM_PATH"; do
    asset_name="$(basename "$asset_path")"
    local_digest="sha256:$(sha256sum "$asset_path" | awk '{print $1}')"
    remote_digest="$(gh api "repos/$CATALOG_REPO/releases/tags/$CATALOG_TAG" \
      --jq ".assets[] | select(.name == \"$asset_name\") | (.digest // empty)" | head -n 1 || true)"

    if [[ -z "$remote_digest" ]]; then
      existing_name="$(gh release view "$CATALOG_TAG" --repo "$CATALOG_REPO" \
        --json assets --jq ".assets[] | select(.name == \"$asset_name\") | .name" || true)"
      if [[ "$existing_name" == "$asset_name" ]]; then
        echo "::error::Catalog asset '$asset_name' exists but its digest is unavailable. Refusing to overwrite it."
        exit 1
      fi
      gh release upload "$CATALOG_TAG" "$asset_path" --repo "$CATALOG_REPO"
    elif [[ "$remote_digest" == "$local_digest" ]]; then
      echo "Catalog asset '$asset_name' already matches the source release; leaving it unchanged."
    else
      echo "::error::Catalog asset '$asset_name' has digest $remote_digest, expected $local_digest. Refusing to overwrite it."
      exit 1
    fi
  done
else
  gh release create "$CATALOG_TAG" "$APK_PATH" "$CHECKSUM_PATH" \
    --repo "$CATALOG_REPO" \
    --title "$VERSION_NAME" \
    --notes-file "$NOTES_PATH" \
    --target main
fi

echo "LSPosed catalog release published: https://github.com/$CATALOG_REPO/releases/tag/$CATALOG_TAG"
