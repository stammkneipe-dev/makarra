#!/usr/bin/env bash
# All offline UI tests by default. To focus: scripts/a11y.sh -only-testing:MakarraUITests/AccessibilityAuditTests
set -euo pipefail
exec /usr/bin/python3 -B "$(dirname "$0")/simulator_tests.py" MakarraUITests "$@"
