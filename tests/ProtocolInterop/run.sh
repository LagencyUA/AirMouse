#!/usr/bin/env bash
# Encrypted login: the C# host side (net/SecureChannel.cs) against the Kotlin phone side (network/SecureChannel.kt)
# over a real socket. Needs: dotnet SDK, kotlinc, java.  Run from this folder:  ./run.sh
set -euo pipefail
cd "$(dirname "$0")"
KT_SRC="../../airmouse-client-android/app/src/main/java/com/lagency/airmouse/network/SecureChannel.kt"

dotnet build -nologo -v q
kotlinc kt/Client.kt "$KT_SRC" -include-runtime -d client.jar 2>/dev/null

dotnet run --no-build -- 4 > host.log &        # the host answers 4 logins
HOST=$!
sleep 3
ok=0
for i in 1 2; do
  java -cp client.jar com.lagency.airmouse.network.ClientKt Ab3xYz | grep -q "ok=true" && ok=$((ok+1))
done
bad=0
for pin in WRONG1 ab3xyz; do                    # wrong PIN and wrong case must both be refused
  java -cp client.jar com.lagency.airmouse.network.ClientKt "$pin" | grep -q "invalid pin" && bad=$((bad+1))
done
wait $HOST || true
echo "right PIN accepted: $ok/2, wrong PIN refused: $bad/2"
[ "$ok" = 2 ] && [ "$bad" = 2 ] && echo PASS || { echo FAIL; exit 1; }
