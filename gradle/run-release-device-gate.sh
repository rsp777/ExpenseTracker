#!/usr/bin/env bash
set -euo pipefail

: "${ANDROID_SERIAL:?Set ANDROID_SERIAL to the disposable test device}"
: "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK directory}"
adb_bin=${ADB:-adb}
package=com.tracker.expensetracker.regression110qa
app=app/build/outputs/apk/debug/app-debug.apk
runner=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
build_tools=$(printf '%s\n' "$ANDROID_HOME"/build-tools/*/aapt* | sed -nE '/\/aapt(\.exe)?$/p' | sort -V | tail -n 1)

if [[ ! -f "$build_tools" ]]; then
  echo "Android Build Tools aapt is required" >&2
  exit 1
fi

verify_package() {
  local apk=$1 expected=$2 metadata
  metadata=$("$build_tools" dump badging "$apk")
  if [[ "$metadata" != "package: name='$expected' "* ]]; then
    echo "Expected $expected in $apk. Build with gradle/regression-device.init.gradle." >&2
    exit 1
  fi
}

verify_package "$app" "$package"
verify_package "$runner" "$package.test"
device=("$adb_bin" -s "$ANDROID_SERIAL")
api=$("${device[@]}" shell getprop ro.build.version.sdk | tr -d '\r')
if [[ ! "$api" =~ ^[0-9]+$ || "$api" -lt 26 ]]; then
  echo "Expected an Android API 26 or newer device" >&2
  exit 1
fi
reports="app/build/reports/release-device-gate/api-$api"
mkdir -p "$reports"
{
  printf 'Android API: %s\n' "$api"
  printf 'Device model: '
  "${device[@]}" shell getprop ro.product.model
  printf 'ABI: '
  "${device[@]}" shell getprop ro.product.cpu.abi
} > "$reports/device.txt"
"${device[@]}" install --no-streaming -r "$app"
"${device[@]}" install --no-streaming -r "$runner"

tests=(
  ui.DocumentPickerDeviceTest#encryptedBackupCreationOpensDocumentPickerAfterPassphraseConfirmation
  data.local.BudgetMigrationTest
  data.local.LedgerStorageDeviceTest
  data.backup.DataBackupDeviceTest
  data.repository.RecurringExpenseDeviceTest
  ui.AnalyticsAccessibilityDeviceTest
  ui.ForecastHistoryDeviceTest
  ui.AppEntryPointRegressionDeviceTest
)

failed=0
# Run the picker before Compose tests on API 26, where the platform can
# retain a stale UI automation connection even across invocations.
for test in "${tests[@]}"; do
  report="$reports/${test//\#/_}.log"
  if ! "${device[@]}" shell am instrument -w -e class "com.tracker.expensetracker.$test" \
      "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$report" ||
    ! grep -Eq '^OK \([1-9][0-9]* tests?\)' "$report"; then
    echo "Device regression failed: $test" >&2
    failed=1
  fi
done
exit "$failed"
