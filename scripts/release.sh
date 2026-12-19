#!/usr/bin/env bash
set -euo pipefail

if [ "$#" -lt 1 ] || [ "$#" -gt 2 ]; then
  echo "Usage: ./scripts/release.sh <version> [notes_or_file]" >&2
  exit 1
fi

RAW_VERSION="$1"
VERSION="${RAW_VERSION#v}"
if ! [[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo "Error: invalid semver '$RAW_VERSION'. Expected format: 1.2.3 or v1.2.3" >&2
  exit 1
fi
TAG="v${VERSION}"

REPO_ROOT="$(git rev-parse --show-toplevel)"
cd "$REPO_ROOT"

if git rev-parse -q --verify "refs/tags/${TAG}" >/dev/null; then
  echo "Error: tag ${TAG} already exists locally." >&2
  exit 1
fi

if ! git diff --cached --quiet; then
  echo "Committing staged changes for ${TAG}..."
  git commit -m "chore(release): ${TAG}"
fi

if ! git diff --quiet; then
  echo "Error: working tree has unstaged changes. Stage or stash them before releasing." >&2
  exit 1
fi

NOTES=""
if [ "$#" -eq 2 ]; then
  ARG="$2"
  if [ -f "$ARG" ]; then
    NOTES="$(cat "$ARG")"
  else
    NOTES="$(printf '%b' "$ARG")"
  fi
else
  PREV_TAG="$(git describe --tags --abbrev=0 2>/dev/null || true)"
  if [ -n "$PREV_TAG" ]; then
    COMMITS="$(git log "${PREV_TAG}..HEAD" --pretty=format:'- %s')"
  else
    COMMITS="$(git log -n 20 --pretty=format:'- %s')"
  fi
  if [ -n "$COMMITS" ]; then
    NOTES="## Что нового"$'\n'"${COMMITS}"
  fi
fi

echo "Pushing main to origin..."
git push origin main

echo "Creating annotated tag ${TAG}..."
if [ -n "$(printf '%s' "$NOTES" | tr -d '[:space:]')" ]; then
  git tag -a "$TAG" -m "$NOTES"
else
  git tag -a "$TAG" -m "Release ${TAG}"
fi

echo "Pushing tag ${TAG} to origin..."
git push origin "$TAG"

if ! command -v gh >/dev/null 2>&1; then
  echo "Tag ${TAG} pushed. Install GitHub CLI (gh) to watch release.yml automatically."
  exit 0
fi

echo "Waiting for release.yml workflow run for ${TAG}..."
RUN_ID=""
for _ in $(seq 1 12); do
  RUN_ID="$(gh run list --workflow release.yml --branch "$TAG" --limit 1 --json databaseId --jq '.[0].databaseId // empty' 2>/dev/null || true)"
  if [ -n "$RUN_ID" ]; then
    break
  fi
  sleep 3
done

if [ -z "$RUN_ID" ]; then
  echo "Could not find workflow run yet. Check status with: gh run list --workflow release.yml" >&2
  exit 0
fi

echo "Watching workflow run #${RUN_ID}..."
gh run watch "$RUN_ID" --exit-status
