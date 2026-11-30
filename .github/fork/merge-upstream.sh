#!/usr/bin/env bash
# Fork only. Merges upstream into the checked-out branch and keeps upstream's own
# CI out of it: its workflows and Dependabot config are dropped, whether upstream
# changed them or added new ones, so nothing but this fork's Linux builds can run
# here. Use it for every upstream merge, in CI and by hand:
#   git fetch upstream && git checkout bandit && .github/fork/merge-upstream.sh
# A real conflict stops it with the merge still open: resolve, commit, push.
set -euo pipefail

ref="${1:-upstream/main}"

# The only workflows this fork keeps; anything else under .github/workflows is upstream's.
ours='^\.github/workflows/fork-(sync|guard)\.yml$'

if git merge --no-ff --no-commit "$ref"; then status=0; else status=$?; fi
if ! git rev-parse -q --verify MERGE_HEAD >/dev/null; then
  # Nothing to merge (status 0), or git refused to start one.
  exit "$status"
fi

git ls-files -- .github/workflows .github/dependabot.yml .github/dependabot.yaml |
  sort -u | { grep -Ev "$ours" || true; } |
  while IFS= read -r path; do
    git rm -q -f -- "$path"
  done

conflicts=$(git diff --name-only --diff-filter=U)
if [ -n "$conflicts" ]; then
  echo "Upstream conflicts with this branch in:" >&2
  printf '  %s\n' $conflicts >&2
  echo "Resolve them, then: git commit && git push" >&2
  exit 1
fi

git commit --no-edit -q
echo "Merged $ref without upstream's workflows."
