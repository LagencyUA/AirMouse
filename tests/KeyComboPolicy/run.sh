#!/usr/bin/env bash
# The key combination rules must be identical on the host (C#) and in the app (Kotlin).
# Needs: dotnet SDK, kotlinc, java.  Run from this folder:  ./run.sh
set -euo pipefail
cd "$(dirname "$0")"
dotnet run -v q
KT_SRC="../../airmouse-client-android/app/src/main/java/com/lagency/airmouse/util/KeyComboPolicy.kt"
kotlinc kt/T.kt kt/T2.kt "$KT_SRC" -include-runtime -d policy.jar 2>/dev/null
java -cp policy.jar TKt
java -cp policy.jar T2Kt
