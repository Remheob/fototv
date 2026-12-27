#!/bin/bash
# Baut out/fototv.apk ohne Android Studio.
# Pakete (Ubuntu): aapt apksigner zipalign dalvik-exchange libandroid-23-java
# LIB enthält android-all-9 (Robolectric) und zxing core-3.3.3 von Maven Central.
# KEY ist der Signaturschlüssel. Updates brauchen immer denselben Schlüssel.
set -euo pipefail
cd "$(dirname "$0")"
LIB=${LIB:-/tmp/lib}; KEY=${KEY:?Pfad zum Keystore fehlt}; PASS=${PASS:-fototv}
RES=/usr/lib/android-sdk/platforms/android-23/android.jar
read -r CODE NAME < version.txt # daran erkennt die App auch, dass es ein Update gibt
rm -rf out; mkdir -p out/classes
javac -nowarn -encoding UTF-8 --release 8 -cp "$(echo "$LIB"/android-all-9-*.jar):$LIB/core-3.3.3.jar" -d out/classes $(find src -name '*.java')
# Nur die Teile von zxing, die einen QR-Code schreiben. Hält die APK klein.
Z=com/google/zxing
unzip -q "$LIB/core-3.3.3.jar" "$Z/BarcodeFormat.class" "$Z/EncodeHintType.class" "$Z/Writer*.class" "$Z/Dimension.class" \
  "$Z/common/BitMatrix.class" "$Z/common/BitArray.class" "$Z/common/CharacterSetECI.class" "$Z/common/reedsolomon/GenericGF*.class" \
  "$Z/common/reedsolomon/ReedSolomonEncoder.class" "$Z/qrcode/QRCodeWriter.class" "$Z/qrcode/encoder/*" \
  "$Z/qrcode/decoder/ErrorCorrectionLevel.class" "$Z/qrcode/decoder/Mode.class" "$Z/qrcode/decoder/Version*.class" \
  "$Z/FormatException.class" "$Z/ReaderException.class" -d out/classes
dalvik-exchange --dex --no-locals --positions=none --min-sdk-version=28 --output=out/classes.dex out/classes
aapt package -f -M AndroidManifest.xml -S res -A assets -I "$RES" --min-sdk-version 28 --target-sdk-version 28 --version-code "$CODE" --version-name "$NAME" -F out/raw.apk
# Native Bibliotheken baut native/build.sh
(cd out && aapt add raw.apk classes.dex >/dev/null)
(cd native && aapt add ../out/raw.apk lib/arm64-v8a/libairplay_native.so lib/armeabi-v7a/libairplay_native.so >/dev/null)
zipalign -f 4 out/raw.apk out/fototv.apk
apksigner sign --v2-signing-enabled true --ks "$KEY" --ks-pass "pass:$PASS" out/fototv.apk
apksigner verify --verbose out/fototv.apk | head -4
