#!/usr/bin/env bash
set -euo pipefail

./gradlew :app:testDebugUnitTest \
  --tests "de.henni9000.ui.inspect.UiSnapshotAuditTest" \
  --no-configuration-cache \
  --console=plain \
  --max-workers=2

echo ""
echo "UI snapshots and audit report generated under app/build/ui-snapshots/"
ls -lh app/build/ui-snapshots/
