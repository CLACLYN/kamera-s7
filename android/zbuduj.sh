#!/bin/bash
# Ubuntu: apt install aapt apksigner zipalign dalvik-exchange libandroid-23-java android-framework-res libasm-java
# Użycie: KLUCZ=/sciezka/klucz.jks HASLO=... android/zbuduj.sh
set -euo pipefail
cd "$(dirname "$0")"; B=$(mktemp -d); J=/usr/lib/android-sdk/platforms/android-23/android.jar; ASM=/usr/share/java/asm.jar:/usr/share/java/asm-tree.jar
mkdir -p "$B"/{klasy,narz}
javac -encoding UTF-8 -cp $ASM -d "$B/narz" narzedzia/*.java; java -cp "$ASM:$B/narz" Lambdy libs/libwebrtc.jar "$B/webrtc.jar"
javac -Xlint:-options -nowarn -source 8 -target 8 -encoding UTF-8 -bootclasspath $J -cp libs/libwebrtc.jar:libs/zxing-core-3.4.1.jar -d "$B/klasy" $(find src -name '*.java')
(cd "$B/klasy" && zip -qr ../klasy.jar .); java -cp "$ASM:$B/narz" Interfejsy "$B/razem.jar" "$B/webrtc.jar" "$B/klasy.jar"
dalvik-exchange --dex --min-sdk-version=21 --output="$B/classes.dex" "$B/razem.jar" libs/zxing-core-3.4.1.jar
# Od wersji 10 aplikacja ma nową nazwę pakietu i nowy klucz, bo klucz wersji 1-9 przepadł.
aapt package -f -M AndroidManifest.xml --rename-manifest-package pl.kamera.domowa10 -S res -I /usr/share/android-framework-res/framework-res.apk -F "$B/a.apk"
(cd "$B" && aapt add a.apk classes.dex >/dev/null); cp -r libs/lib "$B/lib"; (cd "$B" && zip -qr a.apk lib)
zipalign -f 4 "$B/a.apk" "$B/b.apk"
apksigner sign --ks "$KLUCZ" --ks-pass env:HASLO --min-sdk-version 21 --v1-signing-enabled true --v2-signing-enabled true --out ../kamera.apk "$B/b.apk"
echo "{\"apk\":$(grep -oP 'versionCode="\K\d+' AndroidManifest.xml)}" > ../wersja.json; rm -f ../kamera.apk.idsig; [ -n "${ZOSTAW:-}" ] && cp "$B/razem.jar" "$ZOSTAW"; rm -r "$B"
