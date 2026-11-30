#!/usr/bin/env bash
# Publish a service's Allure report to GitHub Pages (the gh-pages branch), in the folder <service>/, with the trend
# history of earlier runs on main. Each service writes only its own folder, so if the other service pushes first,
# this one redoes its commit on top of that and pushes again.
#
#   .github/scripts/publish-allure-report.sh <service> <allure-results-dir>
set -euo pipefail

SERVICE=$1
RESULTS=$2
SITE="$RUNNER_TEMP/gh-pages"
REPORT="$RUNNER_TEMP/allure-report"
HERE=$(cd "$(dirname "$0")" && pwd)

if [ ! -d "$RESULTS" ] || [ -z "$(ls -A "$RESULTS")" ]; then
  echo "::warning::No Allure results for $SERVICE: the build stopped before the tests ran"
  exit 0
fi

git config --global user.name 'github-actions[bot]'
git config --global user.email '41898282+github-actions[bot]@users.noreply.github.com'

# A worktree of the latest gh-pages (created empty the first time), so the push uses the checkout's credentials
fresh_site() {
  git worktree remove --force "$SITE" 2>/dev/null || true
  git branch -D gh-pages 2>/dev/null || true
  if git fetch --quiet --depth 1 origin gh-pages 2>/dev/null; then
    git worktree add --quiet -b gh-pages "$SITE" FETCH_HEAD
  else
    git worktree add --quiet --orphan -b gh-pages "$SITE"
  fi
}

fresh_site

# Allure draws its trend graphs from the history folder of the previous report
if [ -d "$SITE/$SERVICE/history" ]; then
  cp -R "$SITE/$SERVICE/history" "$RESULTS/history"
fi
"$HERE/allure.sh" generate --clean "$RESULTS" -o "$REPORT"

for attempt in 1 2 3 4 5; do
  [ "$attempt" -gt 1 ] && fresh_site
  rm -rf "${SITE:?}/$SERVICE"
  cp -R "$REPORT" "$SITE/$SERVICE"
  touch "$SITE/.nojekyll"   # serve the files as they are, without Jekyll
  if [ ! -f "$SITE/index.html" ]; then
    cat > "$SITE/index.html" <<'HTML'
<!doctype html>
<html lang="en"><head><meta charset="utf-8"><title>ddd-microservices-lab test reports</title></head>
<body><h1>Test reports (Allure, main branch)</h1>
<ul><li><a href="order-service/">order-service</a></li><li><a href="inventory-service/">inventory-service</a></li></ul>
</body></html>
HTML
  fi
  git -C "$SITE" add --all
  git -C "$SITE" commit --quiet -m "$SERVICE report for ${GITHUB_SHA::7} (run $GITHUB_RUN_NUMBER)"
  if git -C "$SITE" push --quiet origin gh-pages; then
    url="https://${GITHUB_REPOSITORY_OWNER}.github.io/${GITHUB_REPOSITORY#*/}/$SERVICE/"
    echo "Published: $url"
    echo "**$SERVICE Allure report (main, with history):** $url" >> "$GITHUB_STEP_SUMMARY"
    exit 0
  fi
  echo "Push $attempt lost a race with the other service; trying again on top of it"
  sleep $((attempt * 3))
done
echo "::error::Couldn't push the $SERVICE report to gh-pages"
exit 1
