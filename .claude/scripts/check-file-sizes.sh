#!/usr/bin/env bash
# Lists production Kotlin files over the soft size limit of ADR 0054, largest first, and those near it (from 550
# lines): a near file is split before a change grows it past the limit, not after. In Nov/Dec 2026 ten files sat at
# 582-600 lines while each round deferred their split. Reports only, never fails.
# Usage: .claude/scripts/check-file-sizes.sh [limit [near]]   (defaults 600 and 550)
set -euo pipefail
cd "$(dirname "$0")/../.."

limit="${1:-600}"
near="${2:-550}"
sizes=$(git ls-files '*/src/main/*.kt' | xargs wc -l | grep -v ' total$' | sort -rn)
over=$(awk -v limit="$limit" '$1 > limit' <<<"$sizes")
close=$(awk -v limit="$limit" -v near="$near" '$1 > near && $1 <= limit' <<<"$sizes")

if [ -z "$over" ]; then
  echo "No production Kotlin file has more than $limit lines."
else
  echo "Production Kotlin files over $limit lines (split candidates, ADR 0054):"
  echo "$over"
fi
if [ -n "$close" ]; then
  echo "Near the limit (over $near lines; split before adding to them, ADR 0054):"
  echo "$close"
fi
