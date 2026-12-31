#!/bin/sh
# Runs every Python unit test in the repository: unittest discovery in each directory that
# holds a tracked test_*.py, so a new test file is picked up without being listed anywhere.
# Needs the packages in scripts/requirements.txt.
set -eu
cd "$(dirname "$0")/.."

dirs=$(git ls-files -- 'test_*.py' '*/test_*.py' | xargs -n1 dirname | sort -u)
if [ -z "$dirs" ]; then
    echo "no Python tests found" >&2
    exit 1
fi
# Tests create their own git repositories; under a git hook GIT_INDEX_FILE and friends would
# point those at this repository's index.
unset $(git rev-parse --local-env-vars)
for dir in $dirs; do
    echo "== $dir"
    (cd "$dir" && python3 -m unittest discover -p 'test_*.py')
done
