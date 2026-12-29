#!/usr/bin/env bash
# Puts out/ on the branch ci-out/<branch>/<job> as one commit, replacing the last one.
set -euo pipefail
job="$1"
branch="ci-out/${GITHUB_REF_NAME#claude/}-$job"
mkdir -p out && cd out
echo "$GITHUB_SHA" > commit.txt
rm -rf .git && git init -q -b results
git config user.name "github-actions[bot]"
git config user.email "41898282+github-actions[bot]@users.noreply.github.com"
git add -A && git commit -q -m "Results of $job for $GITHUB_SHA"
git push -q -f "https://x-access-token:${GH_TOKEN}@github.com/${GITHUB_REPOSITORY}.git" "results:refs/heads/$branch"
