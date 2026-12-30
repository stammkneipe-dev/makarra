#!/usr/bin/env bash
# Source from ios/. Also held by simulator_tests.py while it owns the project and DerivedData.
mkdir -p build
exec 8>>build/.test.lock
/usr/bin/lockf -st 0 8 || { echo "iOS test gate busy in this worktree. Check the existing log." >&2; exit 1; }
