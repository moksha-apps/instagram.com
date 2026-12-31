#!/bin/sh
# Run at the applet root with MOKSHA_HOME and ANDROID_NDK_HOME set.
set -eu
sh spike/build.sh
# Generate the site bundle and embedded provider assets via the usual CLI.
npm run build
for id in 001 002; do
    "$MOKSHA_HOME/android/gradlew" -p "$PWD" --max-workers=2 -PinstagramSpike="$id" \
        assembleStandaloneDeveloper lintStandaloneDeveloper
    cp build/outputs/apk/standalone/developer/applet-standalone-developer.apk "build/Instagram-$id.apk"
    unzip -p "build/Instagram-$id.apk" "classes*.dex" | LC_ALL=C grep -aq "Lapplet/ComparisonActivity;"
done
# Leave the CLI's ordinary output path pointing at the unnumbered Dev APK.
npm run build
