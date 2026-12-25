#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 3 || ( "$1" != prepare && "$1" != upgrade ) ]]; then
  echo "Usage: ANDROID_SERIAL=emulator-5554 bash $0 prepare|upgrade previous.apk candidate.apk" >&2
  exit 2
fi
: "${ANDROID_SERIAL:?Select a disposable emulator}"
: "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK directory}"
phase=$1
previous=$2
candidate=$3
package=com.tracker.expensetracker
activity="$package/.MainActivity"
adb_bin=${ADB:-adb}
device=("$adb_bin" -s "$ANDROID_SERIAL")
aapt=$(printf '%s\n' "$ANDROID_HOME"/build-tools/*/aapt* | sed -nE '/\/aapt(\.exe)?$/p' | sort -V | tail -n 1)
apksigner="${aapt%/*}/apksigner"
if [[ ! -f "$apksigner" && -f "$apksigner.bat" ]]; then
  apksigner="$apksigner.bat"
fi

if [[ $("${device[@]}" shell getprop ro.kernel.qemu | tr -d '\r') != 1 &&
      $("${device[@]}" shell getprop ro.boot.qemu | tr -d '\r') != 1 ]]; then
  echo "The signed upgrade gate runs only on a disposable emulator" >&2
  exit 1
fi
if [[ ! -f "$aapt" || ! -f "$apksigner" ]]; then
  echo "Android Build Tools aapt and apksigner are required" >&2
  exit 1
fi

version_code() {
  local badging
  badging=$("$aapt" dump badging "$1")
  if [[ "$badging" != "package: name='$package' "* ]] ||
      grep -q '^application-debuggable' <<< "$badging"; then
    echo "Expected a non-debuggable Expense Tracker APK: $1" >&2
    return 1
  fi
  sed -nE "s/^package: .* versionCode='([0-9]+)'.*/\1/p" <<< "$badging"
}

certificate() {
  local verification
  verification=$("$apksigner" verify --print-certs "$1") || return 1
  if grep -qi ' certificate DN:.*CN=Android Debug' <<< "$verification"; then
    echo "Expected a distribution-signed APK: $1" >&2
    return 1
  fi
  sed -nE 's/^(Signer|V[0-9.]+ Signer).* certificate SHA-256 digest:[[:space:]]*([[:xdigit:]]{64})[[:space:]]*$/\2/p' \
    <<< "$verification" | sort -fu
}

previous_code=$(version_code "$previous")
candidate_code=$(version_code "$candidate")
previous_cert=$(certificate "$previous")
candidate_cert=$(certificate "$candidate")
if [[ ! "$previous_code" =~ ^[0-9]+$ || ! "$candidate_code" =~ ^[0-9]+$ ||
      "$candidate_code" -le "$previous_code" ||
      ! "$previous_cert" =~ ^[[:xdigit:]]{64}$ || "$candidate_cert" != "$previous_cert" ]]; then
  echo "Upgrade requires a higher version code and the same distribution signer" >&2
  exit 1
fi
sha256sum "$previous" "$candidate"
printf 'Distribution certificate SHA-256: %s\n' "$previous_cert"

installed_code() {
  sed -nE 's/^[[:space:]]*versionCode=([0-9]+).*/\1/p' | head -n 1
}
identity() {
  sed -nE '/^[[:space:]]*(userId|appId|firstInstallTime)=/p' | tr -d '\r'
}
launch() {
  local startup
  startup=$("${device[@]}" shell am start -W -n "$activity")
  printf '%s\n' "$startup"
  grep -q '^Status: ok' <<< "$startup"
}

if [[ "$phase" == prepare ]]; then
  if "${device[@]}" shell pm path "$package" | grep -q '^package:'; then
    echo "Choose a clean emulator. An Expense Tracker installation already exists." >&2
    exit 1
  fi
  "${device[@]}" install --no-streaming "$previous"
  launch
  echo "Create a synthetic expense, a budget, and a recurring schedule before running upgrade."
  exit 0
fi

before=$("${device[@]}" shell dumpsys package "$package")
if [[ "$(installed_code <<< "$before")" != "$previous_code" ]]; then
  echo "Install the previous version with prepare and seed its test data first" >&2
  exit 1
fi
before_identity=$(identity <<< "$before")
if ! grep -Eq '(userId|appId)=' <<< "$before_identity" || ! grep -q 'firstInstallTime=' <<< "$before_identity"; then
  echo "Could not read the installed app identity" >&2
  exit 1
fi
"${device[@]}" install --no-streaming -r "$candidate"
after=$("${device[@]}" shell dumpsys package "$package")
if [[ "$(installed_code <<< "$after")" != "$candidate_code" || "$(identity <<< "$after")" != "$before_identity" ]]; then
  echo "The upgrade failed the installed-version or app-identity check" >&2
  exit 1
fi
"${device[@]}" shell am force-stop "$package"
launch
printf 'Upgraded version code %s to %s with the same UID and install timestamp.\n' "$previous_code" "$candidate_code"
echo "Verify the synthetic expense, budget, schedule, and preferences in the UI."
