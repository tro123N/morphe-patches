#!/bin/bash
set -euo pipefail
# End-to-end resource and DEX regression. Synthetic APK, no proprietary binaries or network needed.
# CLI_JAR, OURS_MPP and ANDROID_JAR are absolute paths. Add SDK build-tools to PATH.
: "${CLI_JAR:?}" "${OURS_MPP:?}" "${ANDROID_JAR:?}"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
mkdir -p res/{values,values-night,layout,drawable,color} classes dex
cat > AndroidManifest.xml <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.google.android.apps.maps" android:versionCode="1" android:versionName="26.44.06">
<uses-sdk android:minSdkVersion="29" android:targetSdkVersion="35"/>
<application android:name="com.example.TestMaps" android:theme="@android:style/Theme.Material.NoActionBar"><activity android:name="com.example.TestActivity" android:exported="true"/></application>
</manifest>
XML
cat > res/values/colors.xml <<'XML'
<resources>
<color name="gm3_surface">#FFFAFAFA</color>
<color name="geo_sys_color_primary">#FF0B57D0</color>
<color name="geo_sys_color_info">#FF0B57D0</color>
<color name="geo_sys_color_aqua_selected_container">#BBA9DDE9</color>
<color name="geo_sys_color_aqua_on_primary_container">#FFFFFFFF</color>
<color name="geo_sys_color_aqua_negative_container">#FFFFF0EF</color>
<attr name="geoColorLightPrimary" format="color"/>
<attr name="geoColorDarkPrimary" format="color"/>
<attr name="geoColorDarkOnPrimaryContainer" format="color"/>
<attr name="geoColorLightPositive" format="color"/>
<style name="Geo" parent="">
    <item name="geoColorLightPrimary">#FF007B8B</item>
    <item name="geoColorDarkPrimary">#FF58B9CA</item>
    <item name="geoColorDarkOnPrimaryContainer">#FF002025</item>
    <item name="geoColorLightPositive">#FF2B7F3F</item>
</style>
<color name="traffic_surface">#FF222222</color>
<color name="route_polyline">#FF1759D8</color>
<color name="neutral_alias">@color/gm3_surface</color>
<color name="route_preview_background">#AA191A1A</color>
<color name="saved_place_card">#FF181818</color>
<color name="account_menu">#FF383737</color>
<color name="place_sheet_background">#FF232426</color>
<dimen name="searchbox_corner_radius">14dp</dimen>
<dimen name="nav_sheet_corner_radius">9dp</dimen>
<dimen name="speed_card_corner_radius">10dp</dimen>
<style name="TextAppearance.Title" parent=""><item name="android:letterSpacing">0.02</item><item name="android:textColor">#FFE5E6E7</item></style>
</resources>
XML
echo '<resources><color name="gm3_surface">#FF111113</color><color name="geo_sys_color_aqua_on_primary_container">#FF002025</color><color name="geo_sys_color_primary">#FF58B9CA</color></resources>' > res/values-night/colors.xml
cat > res/drawable/searchbox_panel.xml <<'XML'
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle"><solid android:color="#E5232425"/><corners android:radius="12dp"/></shape>
XML
cat > res/layout/place_sheet.xml <<'XML'
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android" android:layout_width="match_parent" android:layout_height="wrap_content" android:background="#FF343435"/>
XML
cat > res/color/account_menu_text.xml <<'XML'
<selector xmlns:android="http://schemas.android.com/apk/res/android"><item android:state_pressed="true" android:color="#FF33A84D"/><item android:color="#FF222324"/></selector>
XML
cat > TestMaps.java <<'JAVA'
package com.example;
import android.view.*;
import android.content.Context;
public final class TestMaps extends android.app.Application {
 public void onCreate() { super.onCreate(); }
 static class TestActivity extends android.app.Activity {}
 static long pack(int color) { return ((long)color) << 32; }
 static final class DayPalette {
   static long a=pack(0xff007b8b), b=pack(0xff58b9ca), c=pack(0xff014f5a), d=pack(0xff002025);
   static long e=pack(0xffa9dde9), f=pack(0xffc0eaf4), g=pack(0xffeff5f6), info=pack(0xff0b57d0);
 }
 static final class NightPalette {
   static long a=pack(0xff007b8b), b=pack(0xff58b9ca), c=pack(0xff014f5a), d=pack(0xff002025);
   static long e=pack(0xff00363e), f=pack(0xff1a2122), g=pack(0xff252b2c), error=pack(0xffd32f28);
 }
 static final class MapGraphics {
   static long a=pack(0xff007b8b), b=pack(0xff58b9ca);
 }

 static abstract class Token { abstract int color(Context ctx); }
 static final class Attribute extends Token {
  public int color(Context ctx) {
   if(ctx==null) throw new IllegalArgumentException("%s holds an unexpected type: %s (TypedValue.type = %d)");
   return ctx.getColor(1);
  }
 }
 static final class Literal extends Token { int c; int color(Context ctx) { return c; } }
 static final class Resource extends Token { int code; int color(Context ctx) { return ctx.getColor(code); } }
 static final class Holder { View root; public View get(){ return root; } }
 interface Factory { Holder make(ViewGroup root); }
 static final class Home {
    Holder strip;
    public String id(){return "HOME_FRAGMENT_ID";}
    public void bind(Factory f, ViewGroup container) { this.strip=f.make(container); }
 }
}
JAVA
javac -source 11 -target 11 -Xlint:-options -cp "$ANDROID_JAR" -d classes TestMaps.java
jar cf fixture.jar -C classes .
d8 --release --min-api 29 --lib "$ANDROID_JAR" --output dex fixture.jar
aapt2 compile --dir res -o resources.zip
aapt2 link -I "$ANDROID_JAR" --manifest AndroidManifest.xml resources.zip -o maps-fixture.apk
jar uf maps-fixture.apk -C dex classes.dex
if ! java -Xmx2g -jar "$CLI_JAR" patch -p "$OURS_MPP" --exclusive -e "BitChord for Maps" -f \
    -o patched-fixture.apk --unsigned maps-fixture.apk > patch.log 2>&1; then
    cat patch.log
    exit 1
fi
grep -F '3 dynamic palette hooks in 3 Maps resolvers' patch.log
aapt2 dump resources patched-fixture.apk > table
grep -A2 'color/geo_sys_color_primary$' table | grep -q '() #ff0d0d0f'
grep -A2 'color/geo_sys_color_primary$' table | grep -q '(night) #ffffffff'
grep -A2 'color/geo_sys_color_aqua_on_primary_container$' table | grep -q '(night) #ff0d0d0f'
grep -A1 'color/geo_sys_color_aqua_selected_container$' table | grep -q '#bbe5e5ea'
grep -A1 'color/geo_sys_color_aqua_negative_container$' table | grep -q '#fffff0ef'
grep -A1 'color/geo_sys_color_info$' table | grep -q '#ff0b57d0'
grep -Eq 'geoColorLightPrimary\(.*\)=#ff0d0d0f' table
grep -Eq 'geoColorDarkPrimary\(.*\)=#ffffffff' table
grep -Eq 'geoColorDarkOnPrimaryContainer\(.*\)=#ff0d0d0f' table
grep -Eq 'geoColorLightPositive\(.*\)=#ff2b7f3f' table
for val in '#fff7f7f9' '#ff0d0d0f' '#aa0d0d0f' '#ff2c2c2e' '#ff1c1c1e' '#ffe5e5ea' \
        '#ff222222' '#ff1759d8' '@color/gm3_surface' '30.000000dp' '28.000000dp' '10.000000dp' '-0.012'; do
    grep -qF -- "$val" table || { echo "Missing $val"; cat table; exit 1; }
done
aapt2 dump xmltree patched-fixture.apk --file res/drawable/searchbox_panel.xml > panel
aapt2 dump xmltree patched-fixture.apk --file res/layout/place_sheet.xml > sheet
aapt2 dump xmltree patched-fixture.apk --file res/color/account_menu_text.xml > menu
grep -qF '#e51c1c1e' panel
grep -qF '28.000000dp' panel
grep -qF '#ff2c2c2e' sheet
grep -qF '#ff33a84d' menu
grep -qF '#ff1c1c1e' menu
unzip -q patched-fixture.apk 'classes*.dex'
for file in classes*.dex; do
    dexdump -c "$file"
    dexdump -d "$file" | awk '/^Class descriptor|^  Class descriptor/ { host = ($0 ~ /Lcom\/example\/TestMaps/); owner=$0 } host && /invoke-static/ {print} host && /: const / {print owner,$0 >> "literals"}' >> calls
done
grep -qF 'MapsAppearance;.install:' calls
grep -qF 'MapsAppearance;.homeTabs:' calls
grep -qF 'Holder;.bitChordTabs:' calls
test "$(grep -cF 'MapsTone;.color:' calls)" -eq 3
grep -qE 'DayPalette.*#ffe5e5ea' literals
grep -qE 'DayPalette.*#ff0b57d0' literals
grep -qE 'NightPalette.*#ff1c1c1e' literals
grep -qE 'NightPalette.*#ffd32f28' literals
grep -qE 'MapGraphics.*#ff007b8b' literals
if grep -qE 'Palette.*#ff007b8b' literals; then echo 'Unmodified palette'; exit 1; fi
echo 'PASS local APK, application hook, three resolvers, assembled Compose palettes, day and night, search, place sheet and home tabs'
