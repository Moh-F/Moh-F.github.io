#!/usr/bin/env bash
# Trial builds of the store app (android/), used by .github/workflows/store-app.yml:
#   store-trial.sh version   VERSION_NAME
#   store-trial.sh source    fingerprint of everything that ends up in the app
#   store-trial.sh find      tag of the newest trial of this version built from this source (nothing if there is none)
#   store-trial.sh clean     deletes the trials of this version
# find and clean need GH_TOKEN and GH_REPO.
set -euo pipefail
version() { grep '^VERSION_NAME=' android/gradle.properties | cut -d= -f2 | tr -d '[:space:]'; }
# notes, readme and tests are not part of the app
fingerprint() { git ls-tree -r HEAD android | grep -vE '\.md$|/src/test/' | sha256sum | cut -d' ' -f1; }
trials() { # newest first
  gh api "repos/$GH_REPO/releases?per_page=100" --jq '.[] | select(.prerelease) | .tag_name' |
    { grep -E "^trial-store-v$(version | sed 's/\./\\./g')-b[0-9]+$" || true; } | sort -t- -k4.2 -V -r
}
case "${1:-}" in
  version) version ;;
  source) fingerprint ;;
  find)
    want=$(fingerprint)
    for tag in $(trials); do
      if [ "$(gh release download "$tag" --pattern source.txt --output -)" = "$want" ]; then echo "$tag"; exit 0; fi
    done ;;
  clean) for tag in $(trials); do gh release delete "$tag" --cleanup-tag --yes; done ;;
  *) echo "usage: store-trial.sh version|source|find|clean"; exit 2 ;;
esac
