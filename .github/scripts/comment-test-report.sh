#!/usr/bin/env bash
# Write (or update in place) this service's test-report comment on the PR: one comment per service, found again by
# a hidden marker, so each push edits it instead of adding another.
# Needs GH_TOKEN, PR, HEAD_SHA, SERVICE, TESTS, REPORT_URL and RUN_URL (set by the workflow).
set -euo pipefail

marker="<!-- test-report:$SERVICE -->"
report="[Allure report]($REPORT_URL) (download, unzip, open \`index.html\`)"
[ -n "$REPORT_URL" ] || report="no Allure report (the build stopped before the tests ran)"
body="$marker
**$TESTS** at ${HEAD_SHA::7}
$report · [run]($RUN_URL)"

id=$(gh api "repos/$GITHUB_REPOSITORY/issues/$PR/comments" --paginate \
  -q ".[] | select(.body | startswith(\"$marker\")) | .id" | head -1)
if [ -n "$id" ]; then
  gh api -X PATCH "repos/$GITHUB_REPOSITORY/issues/comments/$id" -f body="$body" >/dev/null
  echo "Updated comment $id on PR #$PR"
else
  gh api -X POST "repos/$GITHUB_REPOSITORY/issues/$PR/comments" -f body="$body" >/dev/null
  echo "Commented on PR #$PR"
fi
