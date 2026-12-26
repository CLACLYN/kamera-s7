#!/bin/bash
# Ubuntu: apt install aapt apksigner zipalign dalvik-exchange libandroid-23-java android-framework-res libasm-java
# Użycie: KLUCZ=/sciezka/klucz.jks HASLO=... android/zbuduj.sh
set -euo pipefail
cd "$(dirname "$0")"; B=$(mktemp -d); J=/usr/lib/android-sdk/platforms/android-23/android.jar; ASM=/usr/share/java/asm.jar:/usr/share/java/asm-tree.jar
mkdir -p "$B"/{klasy,narz}
javac -encoding UTF-8 -cp $ASM -d "$B/narz" narzedzia/Lambdy.java; java -cp "$ASM:$B/narz" Lambdy libs/libwebrtc.jar "$B/webrtc.jar"
javac -Xlint:-options -nowarn -source 8 -target 8 -encoding UTF-8 -bootclasspath $J -cp libs/libwebrtc.jar:libs/zxing-core-3.4.1.jar -d "$B/klasy" $(find src -name '*.java')
dalvik-exchange --dex --min-sdk-version=24 --output="$B/classes.dex" "$B/klasy" "$B/webrtc.jar" libs/zxing-core-3.4.1.jar
aapt package -f -M AndroidManifest.xml -S res -I /usr/share/android-framework-res/framework-res.apk -F "$B/a.apk"
(cd "$B" && aapt add a.apk classes.dex >/dev/null); cp -r libs/lib "$B/lib"; (cd "$B" && zip -qr a.apk lib)
zipalign -f 4 "$B/a.apk" "$B/b.apk"
apksigner sign --ks "$KLUCZ" --ks-pass env:HASLO --min-sdk-version 24 --out ../kamera-domowa.apk "$B/b.apk"
echo "{\"apk\":$(grep -oP 'versionCode="\K\d+' AndroidManifest.xml)}" > ../wersja.json; rm -f ../kamera-domowa.apk.idsig; rm -r "$B"
