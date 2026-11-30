#!/usr/bin/env bash
# Сценарий для эмулятора: разрешение, точка «я здесь», нажатие на карту, поиск, виды карты.
set -ux
mkdir -p shots
shot() { adb exec-out screencap -p > "shots/$1.png"; }
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null; adb shell cat /sdcard/ui.xml | tr '>' '\n'; }
center() { sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/'; }
tap_bounds() { read -r x1 y1 x2 y2 <<< "$1"; adb shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2)); }
# Нажать на элемент по его id.
tap_id() { tap_bounds "$(dump | grep "id/$1\"" | center | head -1)"; }
# Нажать на пункт списка в диалоге по номеру (с 1).
tap_item() { tap_bounds "$(dump | grep 'android:id/text1' | center | sed -n "$1p")"; }
# Эмулятор отдаёт координаты, только когда их присылают (сначала долгота).
here() { for _ in 1 2 3 4 5; do adb emu geo fix 49.1064 55.7986; sleep 2; done; }

adb logcat -c
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n com.example.worldmap/.MainActivity
sleep 20
shot 1-permission

adb shell pm grant com.example.worldmap android.permission.ACCESS_FINE_LOCATION
adb shell pm grant com.example.worldmap android.permission.ACCESS_COARSE_LOCATION
adb shell am force-stop com.example.worldmap
adb shell am start -W -n com.example.worldmap/.MainActivity
sleep 25
here
sleep 12
shot 2-my-location

adb shell input tap 400 700
sleep 8
shot 3-tap

tap_id closeCardButton
tap_id worldButton
sleep 10
shot 4-world

tap_id searchInput
sleep 2
adb shell input text "Eiffel%sTower"
sleep 1
adb shell input keyevent 66
sleep 12
shot 5-search
if dump | grep -q 'android:id/text1'; then
  tap_item 1
  sleep 12
fi
shot 6-place

tap_id closeCardButton
tap_id styleButton
sleep 3
shot 7-styles
tap_item 2
sleep 12
shot 8-satellite

tap_id styleButton
sleep 3
tap_item 5
sleep 5
tap_id myLocationButton
here
sleep 12
shot 9-dark-me

adb logcat -d > shots/logcat.txt
# Приложение должно остаться запущенным.
adb shell pidof com.example.worldmap
