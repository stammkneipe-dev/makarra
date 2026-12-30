#!/usr/bin/env bash
# Full iOS gate (ADR-003): phone, string catalogs, watch and every UI test.
set -euo pipefail
exec /usr/bin/python3 -B "$(dirname "$0")/simulator_tests.py" check "$@"
