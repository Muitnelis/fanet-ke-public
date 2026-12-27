#!/bin/bash
# Сборка APK без Gradle и Android SDK (Ubuntu).
# Пакеты: apt install aapt apksigner zipalign dalvik-exchange android-sdk-platform-23 proguard-cli
# Переменная KOTLINC — каталог компилятора Kotlin 2.1.x (kotlinc/bin/kotlinc).
set -e
VCODE=$(grep -oP "versionCode = \K[0-9]+" "$(dirname "$0")/../app/build.gradle.kts")
VNAME=$(grep -oP 'versionName = "\K[^"]+' "$(dirname "$0")/../app/build.gradle.kts")
P=$(cd "$(dirname "$0")/.." && pwd); W=${W:-/tmp/fanet-apk}; AJ=/usr/lib/android-sdk/platforms/android-23/android.jar
rm -rf $W && mkdir -p $W/core $W/app $W/std && cd $W
# 1. Байт-код Java 8 без invokedynamic (dx не выполняет desugaring лямбд)
OPTS="-jvm-target 1.8 -Xlambdas=class -Xsam-conversions=class -Xno-call-assertions -Xno-param-assertions"
$KOTLINC/bin/kotlinc $OPTS $P/core/src/main/kotlin -d core
$KOTLINC/bin/kotlinc $OPTS -no-jdk -cp $AJ:core $P/app/src/main/kotlin -d app
(cd std && unzip -q $KOTLINC/lib/kotlin-stdlib.jar && rm -rf META-INF module-info.class)
(cd core && zip -qr ../in.jar .); (cd app && zip -qr ../in.jar .); (cd std && zip -qr ../std.jar .)
# 2. Удаление неиспользуемых классов стандартной библиотеки Kotlin
cat > pg.cfg <<CFG
-injars in.jar
-injars std.jar
-outjars out.jar
-libraryjars $AJ
-dontobfuscate
-dontoptimize
-dontpreverify
-ignorewarnings
-dontwarn **
-keep class ru.spbpu.fanet.app.** { *; }
-keep class ru.spbpu.fanet.core.** { *; }
CFG
java -jar /usr/share/java/proguard.jar @pg.cfg >/dev/null
# 2а. Нет ли вызовов invokedynamic из стандартной библиотеки: проверка по классам
rm -rf chk_indy && mkdir chk_indy && (cd chk_indy && unzip -q ../out.jar) && python3 $P/tools/check-indy.py chk_indy || exit 1
# проверка: у каждого компонента из манифеста сохранён открытый конструктор без аргументов
# (Android создаёт их через рефлексию; без него приложение падает при запуске)
mkdir -p chk && (cd chk && unzip -qo ../out.jar)
for c in $(grep -oP 'android:name="\.\K[A-Za-z0-9_]+' $P/app/src/main/AndroidManifest.xml); do
  javap -p chk/ru/spbpu/fanet/app/$c.class | grep -q "public ru.spbpu.fanet.app.$c()" || { echo "нет конструктора: $c"; exit 1; }
done
# 3. DEX, упаковка, выравнивание, подпись
dalvik-exchange --dex --min-sdk-version=26 --output=classes.dex out.jar
sed 's|<manifest xmlns:android="http://schemas.android.com/apk/res/android">|<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="ru.spbpu.fanet.app" android:versionCode="'"$VCODE"'" android:versionName="'"$VNAME"'">|' \
  $P/app/src/main/AndroidManifest.xml > AndroidManifest.xml
aapt package -f -M AndroidManifest.xml -I $AJ --min-sdk-version 26 --target-sdk-version 33 -F unsigned.apk
aapt add unsigned.apk classes.dex
zipalign -f -p 4 unsigned.apk aligned.apk
# ключ подписи: KEYSTORE (пароль KEYPASS); если не задан — создаётся одноразовый ключ (обновить установленное
# приложение можно только при той же подписи)
if [ -n "$KEYSTORE" ]; then cp "$KEYSTORE" key.jks; KP=${KEYPASS:?задайте KEYPASS}
else KP=android; keytool -genkeypair -keystore key.jks -storepass $KP -keypass $KP -alias fanet -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=FANET KE" >/dev/null 2>&1; fi
apksigner sign --ks key.jks --ks-pass pass:$KP --key-pass pass:$KP --out fanet-ke-check.apk aligned.apk
echo "$W/fanet-ke-check.apk (версия $VNAME)"
