#!/usr/bin/env bash
# Run the Allure 2 command line, downloading it on first use. The version is pinned and the zip is checked against
# its SHA-256, so a changed download fails the step instead of running. To upgrade: take a release at least two weeks
# old from https://repo1.maven.org/maven2/io/qameta/allure/allure-commandline/ and update both lines.
set -euo pipefail

VERSION=2.46.1
SHA256=d25c519bbde940dc953cff8901130ce18b73013dc19a8f8b90b8b4b1c5eb252f

DIR="${RUNNER_TEMP:-/tmp}/allure-$VERSION"
if [ ! -x "$DIR/bin/allure" ]; then
  zip="$DIR.zip"
  curl -fsSL -o "$zip" \
    "https://repo1.maven.org/maven2/io/qameta/allure/allure-commandline/$VERSION/allure-commandline-$VERSION.zip"
  echo "$SHA256  $zip" | sha256sum --check --quiet -
  unzip -q -o "$zip" -d "$(dirname "$DIR")"
fi
exec "$DIR/bin/allure" "$@"
