#!/bin/bash
# 等待 Gradle 构建结束后校验产物并更新交付 APK
cd /workspace || exit 1
while pgrep -f 'GradleWrapperMain|org.gradle.launcher.daemon.bootstrap.GradleDaemon' >/dev/null 2>&1; do
  sleep 15
done

{
  echo "=== build tail ==="
  tail -12 /workspace/.build/build.log
  echo
  APP=app/build/outputs/apk/release/app-release.apk
  if [ ! -f "$APP" ]; then
    echo "RESULT=NO_APK"
    exit 0
  fi
  export JAVA_HOME=/root/.local/share/mise/installs/java/17.0.21.1+2
  export PATH="$JAVA_HOME/bin:$PATH"
  BT=/workspace/.android-sdk/build-tools/35.0.0
  echo "=== apksigner ==="
  "$BT/apksigner" verify --verbose "$APP" 2>&1 | head -8
  echo "=== zipalign ==="
  "$BT/zipalign" -c -P 16 4 "$APP" && echo "zipalign=OK" || echo "zipalign=FAIL"
  cp -f "$APP" /workspace/DExplorer-1.0.0.apk
  echo "=== artifact ==="
  stat -c 'bytes=%s mtime=%y' /workspace/DExplorer-1.0.0.apk
  sha256sum /workspace/DExplorer-1.0.0.apk
  echo "RESULT=OK"
} > /workspace/.build/summary.txt 2>&1
