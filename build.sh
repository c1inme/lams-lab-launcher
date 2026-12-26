#!/bin/bash
# Build APK không cần Android Studio: aapt + javac + dx/d8 + zipalign + apksigner
#   LamsLabLauncher.apk – bản đầy đủ (đọc tên bài / ảnh bìa nhạc, lọc phím vô lăng toàn cục)
set -e
cd "$(dirname "$0")"
# Tìm Android SDK: macOS (Android Studio) → ~/Library/Android/sdk ; Ubuntu → /usr/lib/android-sdk
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
[ -z "$SDK" ] && [ -d "$HOME/Library/Android/sdk" ] && SDK="$HOME/Library/Android/sdk"
[ -z "$SDK" ] && [ -d "$HOME/Library/Developer/Xamarin/android-sdk-macosx" ] && SDK="$HOME/Library/Developer/Xamarin/android-sdk-macosx"
[ -z "$SDK" ] && SDK=/usr/lib/android-sdk
if [ -z "${SDK_JAR:-}" ]; then
  SDK_JAR=$SDK/platforms/android-23/android.jar
  [ -f "$SDK_JAR" ] || SDK_JAR=$(ls -d "$SDK"/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -1)
fi
if [ -d "$SDK/build-tools/debian" ]; then BT=$SDK/build-tools/debian
else BT=$(ls -d "$SDK"/build-tools/*/ 2>/dev/null | sort -V | tail -1); BT=${BT%/}; fi
tool() { if [ -x "$BT/$1" ]; then echo "$BT/$1"; else command -v "$1" || true; fi; }
AAPT=$(tool aapt); ZIPALIGN=$(tool zipalign); APKSIGNER=$(tool apksigner); D8=$(tool d8); DX=$(tool dx)
[ -f "$SDK_JAR" ] || { echo "Không thấy android.jar. Cài SDK Platform (API 23 trở lên) hoặc đặt ANDROID_HOME / SDK_JAR."; exit 1; }
SERVICE='<service android:name=".MediaListener" android:label="@string/media_service" android:exported="true" android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"><intent-filter><action android:name="android.service.notification.NotificationListenerService" /></intent-filter></service><service android:name=".KeyService" android:label="@string/key_service" android:exported="true" android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE"><intent-filter><action android:name="android.accessibilityservice.AccessibilityService" /></intent-filter><meta-data android:name="android.accessibilityservice" android:resource="@xml/key_service" /></service>'
[ -f debug.keystore ] || keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
  -alias carlauncher -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Car Launcher" >/dev/null 2>&1

build_variant() {  # $1 = full
  local V=$1 OUT B=build/$1
  OUT=LamsLabLauncher.apk
  rm -rf $B && mkdir -p $B/classes $B/gen/com/lamslab/launcher
  sed "s#<!--MEDIA_SERVICE-->#$SERVICE#" AndroidManifest.xml > $B/AndroidManifest.xml
  # Hồ sơ xe mặc định biên dịch sẵn (CarProfile.get() lười nạp) – sinh từ assets/cars/kia-seltos-2021.json, từng dòng một để không vượt giới hạn 64 KB của hằng chuỗi
  {
    printf 'package com.lamslab.launcher;\n/** TỰ SINH bởi build.sh từ assets/cars/kia-seltos-2021.json – KHÔNG sửa tay. */\npublic final class CarProfileDefault {\n  public static final String JSON;\n  static {\n    StringBuilder b = new StringBuilder();\n'
    sed -e 's/\\/\\\\/g' -e 's/"/\\"/g' -e 's/\r$//' -e 's/.*/    b.append("&\\n");/' assets/cars/kia-seltos-2021.json
    printf '    JSON = b.toString();\n  }\n}\n'
  } > $B/gen/com/lamslab/launcher/CarProfileDefault.java
  echo "== $OUT"
  "$AAPT" package -f -m -J $B/gen -M $B/AndroidManifest.xml -S res -A assets -I "$SDK_JAR" -F $B/app.unaligned.apk
  javac -nowarn -Xlint:-options -source 8 -target 8 -encoding UTF-8 -bootclasspath "$SDK_JAR" -d $B/classes $(find src $B/gen -name '*.java')
  # Kiểm hồ sơ xe trước khi đóng gói – hồ sơ sai thì DỪNG build (tránh launcher crash vì hồ sơ mặc định hỏng)
  java -cp $B/classes com.lamslab.launcher.CarProfile assets/cars/kia-seltos-2021.json || { echo "Hồ sơ xe không hợp lệ – dừng build"; exit 1; }
  if [ -n "$DX" ]; then "$DX" --dex --min-sdk-version=21 --output=$B/classes.dex $B/classes
  else "$D8" --min-api 21 --lib "$SDK_JAR" --output $B $(find $B/classes -name '*.class'); fi   # build-tools mới chỉ có d8
  (cd $B && "$AAPT" add -k app.unaligned.apk classes.dex >/dev/null)
  "$ZIPALIGN" -f -p 4 $B/app.unaligned.apk $B/app.aligned.apk
  "$APKSIGNER" sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android --ks-key-alias carlauncher \
    --min-sdk-version 21 --out $OUT $B/app.aligned.apk
  "$APKSIGNER" verify --min-sdk-version 21 $OUT && echo "OK -> $(pwd)/$OUT ($(du -h $OUT | cut -f1))"
}
rm -rf build gen
build_variant full
