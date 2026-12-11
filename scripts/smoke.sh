#!/usr/bin/env bash
# Start-up test for one loader: starts the example mod's dev server, starts a
# dev client that joins it, and passes once the server logs the client's reply
# packet ("saw the greeting"). That exercises loading, the update checker,
# both packet directions and joining with optional channels.
#
#   scripts/smoke.sh fabric|neoforge|forge
#
# SMOKE_MC picks another Minecraft version (e.g. 26.2, see mc/).
# SMOKE_SECONDS caps the whole run (default 60). When time is up, everything
# started here is killed; there is no waiting for a clean shutdown.
# Logs land in build/smoke/<loader>/. Exit code 0 means PASS.
set -u
LOADER="${1:?usage: scripts/smoke.sh fabric|neoforge|forge}"
LIMIT="${SMOKE_SECONDS:-60}"
MC_ARG=${SMOKE_MC:+-Pmc=$SMOKE_MC}
cd "$(dirname "$0")/.."
OUT="build/smoke/$LOADER"
mkdir -p "$OUT"
rm -f "$OUT"/*.log

# Dev run folders are git-ignored: write what an unattended run needs.
SERVER_DIR="example-$LOADER/runs/server"
CLIENT_DIR="example-$LOADER/runs/client"
mkdir -p "$SERVER_DIR" "$CLIENT_DIR"
echo "eula=true" > "$SERVER_DIR/eula.txt"
props="$SERVER_DIR/server.properties"
touch "$props"
for kv in online-mode=false white-list=false enforce-whitelist=false; do
  key="${kv%%=*}"
  grep -q "^$key=" "$props" && sed -i "s/^$key=.*/$kv/" "$props" || echo "$kv" >> "$props"
done
opts="$CLIENT_DIR/options.txt"
touch "$opts"
for kv in onboardAccessibility:false skipMultiplayerWarning:true; do
  key="${kv%%:*}"
  grep -q "^$key:" "$opts" && sed -i "s/^$key:.*/$kv/" "$opts" || echo "$kv" >> "$opts"
done

# Minecraft 26.4 on NeoForge and Forge cannot open its game window under Xvfb (renderpearl finds
# no Vulkan device and no matching GLX visual). There the test checks the server only: it must start fully with Mycel loaded.
SERVER_ONLY="${SMOKE_SERVER_ONLY:-}"
if [ -z "$SERVER_ONLY" ]; then
  SERVER_ONLY=0
  [ "$LOADER" != fabric ] && [ "${SMOKE_MC:-}" = 26.4 ] && SERVER_ONLY=1
fi

kill_tree() { local c; for c in $(pgrep -P "$1"); do kill_tree "$c"; done; kill -9 "$1" 2>/dev/null; }
END=$((SECONDS + LIMIT))

./gradlew ":example-$LOADER:runServer" --no-daemon $MC_ARG < /dev/null > "$OUT/server.log" 2>&1 &
SPID=$!
# Quick play connects once, so give the server a head start; the client
# takes longer to reach its title screen anyway.
until grep -q 'Done (' "$OUT/server.log" 2>/dev/null || [ $SECONDS -ge $((END - LIMIT / 2)) ]; do sleep 1; done
if [ "$SERVER_ONLY" = 1 ]; then
  RESULT="FAIL: the server did not start"
  until grep -q 'Done (' "$OUT/server.log" 2>/dev/null || ! kill -0 $SPID 2>/dev/null || [ $SECONDS -ge $END ]; do sleep 1; done
  if grep -q 'Done (' "$OUT/server.log" && kill -0 $SPID 2>/dev/null; then
    sleep 5
    if ! kill -0 $SPID 2>/dev/null; then RESULT="FAIL: server exited"
    elif grep -qi "mycel" "$OUT/server.log"; then RESULT="PASS (server only)"
    else RESULT="FAIL: Mycel did not load on the server"; fi
  fi
  kill_tree $SPID
  echo "$LOADER: $RESULT"
  [ "$RESULT" = "PASS (server only)" ] && exit 0
  echo "--- last server lines"; tail -25 "$OUT/server.log"
  exit 1
fi
./gradlew ":example-$LOADER:runClient" --no-daemon $MC_ARG -PquickPlay=localhost:25565 > "$OUT/client.log" 2>&1 &
CPID=$!

RESULT="TIMEOUT after ${LIMIT}s"
while [ $SECONDS -lt $END ]; do
  if grep -q "saw the greeting" "$OUT/server.log"; then RESULT="PASS"; break; fi
  if grep -q "lost connection" "$OUT/server.log"; then
    RESULT="FAIL: $(grep 'lost connection' "$OUT/server.log" | tail -1 | cut -c1-200)"; break
  fi
  if ! kill -0 $SPID 2>/dev/null; then RESULT="FAIL: server exited"; break; fi
  sleep 1
done
kill_tree $CPID
kill_tree $SPID

echo "$LOADER: $RESULT"
if [ "$RESULT" != PASS ]; then
  echo "--- last server lines"; tail -15 "$OUT/server.log"
  echo "--- client errors"; grep -E "Exception|Caused by|ERROR" "$OUT/client.log" | tail -15
  exit 1
fi
