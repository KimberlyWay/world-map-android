#!/usr/bin/env bash
# Сценарий для эмулятора (экран Pixel 5, 1080x2340): разрешение, точка «я здесь», нажатие, поиск, виды карты.
set -ux
mkdir -p shots
shot() { adb exec-out screencap -p > "shots/$1.png"; }
tap() { adb shell input tap "$1" "$2"; }
# Кнопки приложения.
SEARCH="400 242"; MY_LOCATION="981 1219"; WORLD="981 1378"; STYLE="981 1538"
# Эмулятор отдаёт координаты, только когда их присылают (сначала долгота).
here() { for _ in 1 2 3 4 5; do adb emu geo fix 49.1064 55.7986; sleep 2; done; }
# Первый пункт списка найденных мест (если он открылся).
first_result() {
  for _ in 1 2 3 4 5; do
    adb shell rm -f /sdcard/ui.xml
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    b=$(adb shell cat /sdcard/ui.xml 2>/dev/null | tr '>' '\n' | grep 'android:id/text1' | sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/' | head -1)
    if [ -n "$b" ]; then read -r x1 y1 x2 y2 <<< "$b"; tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2)); return; fi
    sleep 3
  done
}

# Свежий эмулятор первые минуты тормозит: ждём и скрываем системные окна «не отвечает».
adb shell settings put global hide_error_dialogs 1
sleep 90
adb logcat -c
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n com.example.worldmap/.MainActivity
sleep 20
shot 1-permission

adb shell am force-stop com.example.worldmap
adb shell pm grant com.example.worldmap android.permission.ACCESS_FINE_LOCATION
adb shell pm grant com.example.worldmap android.permission.ACCESS_COARSE_LOCATION
here
adb shell am start -W -n com.example.worldmap/.MainActivity
sleep 20
here
sleep 20
shot 2-my-location

tap 400 800
sleep 15
shot 3-tap

tap $WORLD
sleep 15
shot 4-world

tap $SEARCH
sleep 3
adb shell input text "Eiffel%sTower"
sleep 2
adb shell input keyevent 66
sleep 15
shot 5-search
first_result
sleep 20
shot 6-place

tap $STYLE
sleep 5
shot 7-styles
tap 400 1135
sleep 20
shot 8-satellite

tap $MY_LOCATION
here
sleep 15
tap $STYLE
sleep 5
tap 400 1531
sleep 15
shot 9-dark-me

adb logcat -d > shots/logcat.txt
# Приложение должно остаться запущенным.
adb shell pidof com.example.worldmap
