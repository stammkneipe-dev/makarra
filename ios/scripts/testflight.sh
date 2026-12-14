#!/usr/bin/env bash
# Archives a Release build and uploads it to TestFlight with the App Store Connect API key.
# The archive is signed for development (automatic signing, through the API key, so Xcode can
# fetch development profiles with HealthKit for the watch app). The export re-signs it with the
# local "Apple Distribution" certificate and the App Store profiles "Makarra AppStore",
# "Makarra Widgets AppStore" and "Makarra Watch AppStore", created once through the API key. Cloud signing needs an Admin
# key, and ours is App Manager, so the export signs locally.
# Needs Henry's go for every upload. Usage: ios/scripts/testflight.sh [--validate-only] [--whats-new TEXT]
# Uploading alone only reaches internal testers. After a real upload,
# scripts/testflight_distribute.py waits for processing, sets export compliance and the
# de-DE What-to-Test text (the argument, else recent commit subjects), adds the build to
# every beta group (internal all-builds groups included automatically) and submits it for
# Beta App Review for the external groups, among them the public-link group. That step is
# skipped with --validate-only and is idempotent: re-run it standalone with the build
# number to retry distribution without uploading again.
# The build number is the UTC time of the upload (YYYYMMDDHHMM): always higher than the last one,
# and unrelated to the commit count, which squash merges keep flat.
set -euo pipefail

cd "$(dirname "$0")/.."

KEY_ID="C2FCS895DA"
ISSUER_ID="c0544bd8-b655-4173-91f7-d933e1fbdba8"
KEY_PATH="$HOME/.appstoreconnect/private_keys/AuthKey_${KEY_ID}.p8"
ARCHIVE="build/Makarra.xcarchive"
EXPORT="build/export"
BUILD_NUMBER="$(date -u +%Y%m%d%H%M)"

[ -f "$KEY_PATH" ] || { echo "testflight.sh: API key missing at $KEY_PATH" >&2; exit 1; }
[ -z "$(git status --porcelain)" ] || { echo "testflight.sh: working tree not clean" >&2; exit 1; }

export DEVELOPER_DIR="${DEVELOPER_DIR:-/Applications/Xcode.app/Contents/Developer}"
xcodegen generate --spec project.yml --quiet
rm -rf "$ARCHIVE" "$EXPORT"

xcodebuild archive \
  -project Makarra.xcodeproj \
  -scheme Makarra \
  -configuration Release \
  -destination "generic/platform=iOS" \
  -archivePath "$ARCHIVE" \
  -allowProvisioningUpdates \
  -authenticationKeyPath "$KEY_PATH" \
  -authenticationKeyID "$KEY_ID" \
  -authenticationKeyIssuerID "$ISSUER_ID" \
  CURRENT_PROJECT_VERSION="$BUILD_NUMBER" \
  -quiet

DESTINATION="upload"
WHATS_NEW=""
while [ $# -gt 0 ]; do
  case "$1" in
    --validate-only) DESTINATION="export" ;;
    --whats-new) shift; WHATS_NEW="${1:-}" ;;
    --whats-new=*) WHATS_NEW="${1#--whats-new=}" ;;
    *) echo "testflight.sh: unknown argument $1" >&2; exit 1 ;;
  esac
  shift
done

cat > build/ExportOptions.plist <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
	<key>method</key><string>app-store-connect</string>
	<key>destination</key><string>${DESTINATION}</string>
	<key>teamID</key><string>NFA76YYT27</string>
	<key>signingStyle</key><string>manual</string>
	<key>signingCertificate</key><string>Apple Distribution</string>
	<key>provisioningProfiles</key>
	<dict>
		<key>dev.stammkneipe.makarra</key><string>Makarra AppStore</string>
		<key>dev.stammkneipe.makarra.widgets</key><string>Makarra Widgets AppStore</string>
		<key>dev.stammkneipe.makarra.watchkitapp</key><string>Makarra Watch AppStore</string>
	</dict>
	<key>manageAppVersionAndBuildNumber</key><false/>
	<key>testFlightInternalTestingOnly</key><false/>
</dict>
</plist>
PLIST

xcodebuild -exportArchive \
  -archivePath "$ARCHIVE" \
  -exportPath "$EXPORT" \
  -exportOptionsPlist build/ExportOptions.plist \
  -allowProvisioningUpdates \
  -authenticationKeyPath "$KEY_PATH" \
  -authenticationKeyID "$KEY_ID" \
  -authenticationKeyIssuerID "$ISSUER_ID"

if [ "$DESTINATION" = "upload" ]; then
  echo "testflight.sh: distributing build $BUILD_NUMBER to internal and external beta groups"
  DISTRIBUTE_ARGS=(--build-number "$BUILD_NUMBER" --key-id "$KEY_ID" --issuer-id "$ISSUER_ID" --key-path "$KEY_PATH")
  [ -n "$WHATS_NEW" ] && DISTRIBUTE_ARGS+=(--whats-new "$WHATS_NEW")
  python3 scripts/testflight_distribute.py "${DISTRIBUTE_ARGS[@]}"
fi

echo "testflight.sh: build $BUILD_NUMBER ${DESTINATION}ed"
