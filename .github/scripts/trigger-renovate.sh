#!/usr/bin/env bash
# Ask Mend Renovate to run on the deploy repo now, instead of at its next scheduled run, by ticking the "run again"
# box on that repo's Dependency Dashboard: Mend reacts to the edit within a minute or two. Called after an image is
# pushed. Needs RENOVATE_TRIGGER_TOKEN: a fine-grained token with Issues read/write on the deploy repo only.
# Never fails the release: if it can't tick the box, Renovate still picks the image up on its schedule.
set -uo pipefail
REPO="${DEPLOY_REPO:-dafywinf-homelab-platform/ddd-microservices-lab-deploy}"
export GH_TOKEN="${RENOVATE_TRIGGER_TOKEN:-}"

if [ -z "$GH_TOKEN" ]; then
  echo "::warning::RENOVATE_TRIGGER_TOKEN not set: Renovate will deploy this release on its schedule instead"
  exit 0
fi
issue=$(gh issue list -R "$REPO" --author 'app/renovate' --state open --search 'Dependency Dashboard in:title' \
  --json number -q '.[0].number' 2>/dev/null)
if [ -z "$issue" ]; then
  echo "::warning::No Dependency Dashboard found in $REPO: Renovate will run on its schedule"
  exit 0
fi
body=$(gh api "repos/$REPO/issues/$issue" -q .body) || { echo "::warning::Can't read $REPO#$issue"; exit 0; }
if grep -q -- '- \[x\] <!-- manual job -->' <<<"$body"; then
  echo "A Renovate run is already requested on $REPO#$issue"
  exit 0
fi
if ! grep -q -- '- \[ \] <!-- manual job -->' <<<"$body"; then
  echo "::warning::No 'run again' checkbox on $REPO#$issue: Renovate will run on its schedule"
  exit 0
fi
new=${body/'- [ ] <!-- manual job -->'/'- [x] <!-- manual job -->'}
if gh api -X PATCH "repos/$REPO/issues/$issue" -f body="$new" >/dev/null; then
  echo "Requested a Renovate run on $REPO (dashboard #$issue)"
else
  echo "::warning::Couldn't tick the box on $REPO#$issue: Renovate will run on its schedule"
fi
