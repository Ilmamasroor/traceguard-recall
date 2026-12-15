#!/usr/bin/env bash
# Starts every service inside one small container and plays demo steps 1 to 4, so visitors see a finished recall.
# Nothing is kept: a restart creates new keys and empty databases, then plays the demo again.
set -euo pipefail
cd "$(dirname "$0")/../.."
APP=$PWD
RUN=$(mktemp -d)
WEB_PORT=${PORT:-7860}
trap 'kill $(jobs -p) 2>/dev/null || true' EXIT
# The demo repositories are made up, so never contact GitHub from here.
unset PORT GITHUB_TOKEN

rm -rf keys .env demo-repos
node scripts/keys.mjs
token() { sed -n "s/^$1=//p" .env; }
ADMIN_A=$(token ADMIN_TOKEN_A)
ADMIN_B=$(token ADMIN_TOKEN_B)

# Everyone can read. Only a visitor with the judge login can approve, flag, co-sign or check the log.
umask 077
if [ -n "${JUDGE_PASSWORD:-}" ]; then
  printf 'judge:%s\n' "$(printf '%s' "$JUDGE_PASSWORD" | openssl passwd -apr1 -stdin)" > "$RUN/logins"
else
  echo "JUDGE_PASSWORD is not set, so the site is read-only"
  : > "$RUN/logins"
fi
unset JUDGE_PASSWORD
sed -e "s|@RUN@|$RUN|g" -e "s|@APP@|$APP|g" -e "s|@PORT@|$WEB_PORT|" -e "s|@ADMIN_A@|$ADMIN_A|" -e "s|@ADMIN_B@|$ADMIN_B|" \
  deploy/live/nginx.conf > "$RUN/nginx.conf"
# The web server opens first, because hosts expect an open port quickly. The data appears once Java has started.
nginx -e stderr -c "$RUN/nginx.conf" &
echo "Listening on port $WEB_PORT"

initdb -D "$RUN/db" -U tg --auth=trust -E UTF8 --no-sync >/dev/null
postgres -D "$RUN/db" -h 127.0.0.1 -p 5432 -k "$RUN" -c shared_buffers=16MB -c max_connections=20 \
  -c fsync=off -c max_wal_size=64MB -c min_wal_size=32MB -c jit=off &
until pg_isready -q -h 127.0.0.1 -U tg -d postgres; do sleep 0.5; done
for name in tg_org_a tg_org_b tg_tlog; do createdb -h 127.0.0.1 -U tg "$name"; done

opa run --server --addr=127.0.0.1:8181 "$APP/policy/merge.rego" &
export KEYS_DIR=$APP/keys DB_USER=tg DB_PASSWORD=unused
export LOG_URL=http://127.0.0.1:8090 OPA_URL=http://127.0.0.1:8181
RUN_MODE=live ADMIN_A=$ADMIN_A ADMIN_B=$ADMIN_B java -Xmx${JAVA_HEAP:-144m} -Xss512k -XX:+UseSerialGC \
  -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=48m -Dtraceguard.http.seconds=30 -jar "$APP/server.jar" &

play_demo() {
  export WAIT_FACTOR=10 TG_TIMEOUT_MS=120000
  for step in 1 2 3 4; do
    node scripts/demo.mjs $step || { echo "Demo step $step failed. The site stays up with the data so far." >&2; return 0; }
  done
  echo "Demo ready after $SECONDS seconds"
}
play_demo

# If any service stops, stop the container, so that the host restarts it.
wait -n
echo "A service stopped" >&2
exit 1
