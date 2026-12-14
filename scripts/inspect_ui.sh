#!/usr/bin/env bash
set -euo pipefail

./gradlew :app:testDebugUnitTest \
  --tests "com.example.ui.inspect.UiSnapshotAuditTest" \
  --no-configuration-cache \
  --console=plain \
  --max-workers=2

echo ""
echo "UI snapshots and audit report generated under app/build/ui-snapshots/"
ls -lh app/build/ui-snapshots/
