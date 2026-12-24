#!/usr/bin/env bash
# Проверки протокола и расчёта цвета на компьютере, без телефона и Android SDK.
set -euo pipefail
cd "$(dirname "$0")"
rm -rf build/test; mkdir -p build/test
javac -encoding UTF-8 -d build/test src/com/iotbt/ambilight/{Protocol,ColorEngine}.java test/LogicTest.java
java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp build/test LogicTest
