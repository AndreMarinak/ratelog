#!/usr/bin/env bash
# Box side of the full test matrix (2026-12-07; started by tools/boxmatrix/matrix.sh, see docs/testing.md "Full matrix on
# the Linux box"). Builds the jar, then runs every job in parallel, each with its own app (own port) and its own database in
# one Postgres container, the browsers in Playwright's Docker image. Prints a summary table and a final "EXIT <code>" line,
# and stops everything it started (apps by PID, containers by name, databases with their container), also when stopped.
#
#   box-side.sh <run dir> [--skip-tests] [--jobs a,b,...] [--suite x,y]
#
# The run dir is <box dir>/runs/<id> with the source unpacked in <run dir>/src. Optional settings in <box dir>/box.conf
# (shell variables, kept on the box): MVN, M2_REPO, ENV_FILE (holds TMDB_API_KEY), NAME_PREFIX, PORT_FROM, PG_PORT_FROM,
# PW_IMAGE, PG_IMAGE, APP_XMX, JOB_TIMEOUT, KEEP_RUNS, MAX_PARALLEL, MEM_RESERVE_MB, MEM_WEBKIT_MB, MEM_CHROME_MB,
# MEM_OTHER_MB, CONTAINER_MEM.
set -u
RUN="$(cd "$1" && pwd)"; shift
SRC="$RUN/src"
BOX_DIR="$(dirname "$(dirname "$RUN")")"
RUN_ID="$(basename "$RUN")"

MVN=mvn
M2_REPO=""
ENV_FILE="$BOX_DIR/.env"
NAME_PREFIX=ratelog-matrix-
PORT_FROM=8300
PG_PORT_FROM=5600
PW_IMAGE=mcr.microsoft.com/playwright:v1.62.1-noble
PG_IMAGE=postgres:18-alpine
APP_XMX=512m
JOB_TIMEOUT=3000
KEEP_RUNS=5
MAX_PARALLEL=6   # the box is shared: more at once raised the load past its 12 threads (2026-12-08)
# Memory (MB): a job starts only while the estimates of the running jobs fit in what was free at the start minus
# MEM_RESERVE_MB, and the box still has the job's estimate plus half the reserve free right now. Measured 2026-12-07: a
# WebKit suite job (app + browser) about 2300, a Chrome one about 1700. Browser containers are capped at CONTAINER_MEM.
MEM_RESERVE_MB=3000
MEM_WEBKIT_MB=2400
MEM_CHROME_MB=1800
MEM_OTHER_MB=2000
CONTAINER_MEM=3g
# shellcheck disable=SC1091
[ -f "$BOX_DIR/box.conf" ] && . "$BOX_DIR/box.conf"

SKIP_TESTS=0
ONLY=""
SUITE=""
while [ $# -gt 0 ]; do
  case "$1" in
    --skip-tests) SKIP_TESTS=1 ;;
    --jobs) ONLY="$2"; shift ;;
    --suite) SUITE="$2"; shift ;;
    *) echo "unknown argument $1"; echo "EXIT 2"; exit 2 ;;
  esac
  shift
done

# name | kind | what it runs; started in this order (the longest first) as memory allows
ALL_JOBS="
webkit-375|suite|--engine webkit --viewports phone375
webkit-390|suite|--engine webkit --viewports phone390
webkit-430|suite|--engine webkit --viewports phone430
chrome-1440|suite|--engine chrome --viewports desktop
chrome-1728|suite|--engine chrome --viewports mac16
chrome-1536|suite|--engine chrome --viewports win1536
taps|taps|--devices ip13,ip375,ip430,laptop
gates|gates|official-back official-grid list-search asset-sweep avatars private-ratings share-avatar community-more sheet-lock live-search tick-cancel admin-users
"
JOBS=()
while IFS= read -r line; do
  [ -z "$line" ] && continue
  name="${line%%|*}"
  if [ -z "$ONLY" ] || [[ ",$ONLY," == *",$name,"* ]]; then JOBS+=("$line"); fi
done <<< "$ALL_JOBS"
[ ${#JOBS[@]} -gt 0 ] || { echo "no job matches --jobs $ONLY"; echo "EXIT 2"; exit 2; }

PG_NAME="${NAME_PREFIX}pg-$RUN_ID"
mkdir -p "$RUN/jobs"
T0=$(date +%s)
log() { echo "[$(date +%H:%M:%S) +$(( $(date +%s) - T0 ))s] $*"; }

# ---------- cleanup: only what this run started ----------
CLEANED=0
cleanup() {
  [ "$CLEANED" = 1 ] && return
  CLEANED=1
  for f in "$RUN"/jobs/*/container; do [ -f "$f" ] && docker rm -f -v "$(cat "$f")" >/dev/null 2>&1; done
  for f in "$RUN"/jobs/*/app.pid "$RUN"/mvn.pid; do
    [ -f "$f" ] || continue
    pid=$(cat "$f"); kill "$pid" 2>/dev/null
    for _ in $(seq 1 20); do kill -0 "$pid" 2>/dev/null || break; sleep 0.5; done
    kill -9 "$pid" 2>/dev/null
    rm -f "$f"
  done
  docker rm -f -v "$PG_NAME" >/dev/null 2>&1
  # Drop the build output (the jar is 50 MB); logs and screenshots stay for the last KEEP_RUNS runs.
  rm -rf "$SRC/target"
}
PIDS=()
on_signal() { log "stopped: cleaning up"; [ ${#PIDS[@]} -gt 0 ] && kill "${PIDS[@]}" 2>/dev/null; cleanup; echo "EXIT 130"; exit 130; }
trap on_signal INT TERM HUP
trap cleanup EXIT

# Old runs: keep the newest KEEP_RUNS finished ones.
ls -1dt "$BOX_DIR"/runs/*/ 2>/dev/null | tail -n +$((KEEP_RUNS + 1)) | while read -r d; do
  grep -q '^EXIT ' "$d/matrix.log" 2>/dev/null && rm -rf "$d"
done

busy_ports() { ss -ltnH | awk '{print $4}' | sed 's/.*://' ; }
TAKEN=" "
free_port() {
  local p=$1
  while busy_ports | grep -qx "$p" || [[ "$TAKEN" == *" $p "* ]]; do p=$((p + 1)); done
  TAKEN="$TAKEN$p "
  echo "$p"
}

# ---------- 1. images, test dependencies, Postgres ----------
for img in "$PW_IMAGE" "$PG_IMAGE"; do
  docker image inspect "$img" >/dev/null 2>&1 || { log "pulling $img"; docker pull -q "$img" >/dev/null || { echo "EXIT 3"; exit 3; }; }
done
DEPS="$BOX_DIR/deps"
PW_VERSION="${PW_IMAGE##*:v}"; PW_VERSION="${PW_VERSION%%-*}"
PUP_VERSION=$(sed -n 's/.*"puppeteer-core": *"\([^"]*\)".*/\1/p' "$SRC/tools/uitest/package.json")
WANT="{\"name\":\"ratelog-matrix-deps\",\"private\":true,\"dependencies\":{\"puppeteer-core\":\"$PUP_VERSION\",\"playwright-core\":\"$PW_VERSION\"}}"
if [ "$(cat "$DEPS/package.json" 2>/dev/null)" != "$WANT" ] || [ ! -d "$DEPS/node_modules/playwright-core" ]; then
  log "installing puppeteer-core $PUP_VERSION + playwright-core $PW_VERSION into $DEPS"
  mkdir -p "$DEPS" && echo "$WANT" > "$DEPS/package.json"
  timeout 600 docker run --rm --name "${NAME_PREFIX}npm-$RUN_ID" --user "$(id -u):$(id -g)" -e HOME=/tmp -v "$DEPS:/deps" -w /deps \
    "$PW_IMAGE" npm install --silent --no-audit --no-fund > "$RUN/npm.log" 2>&1 || { log "npm install failed (npm.log)"; echo "EXIT 3"; exit 3; }
fi

PG_PORT=$(free_port "$PG_PORT_FROM")
docker run -d --rm --name "$PG_NAME" -e POSTGRES_PASSWORD=postgres -p "127.0.0.1:$PG_PORT:5432" "$PG_IMAGE" \
  -c fsync=off -c synchronous_commit=off -c full_page_writes=off -c max_connections=300 >/dev/null \
  || { log "Postgres did not start"; echo "EXIT 3"; exit 3; }

# ---------- 2. build (in the background, so a stop signal is handled at once) ----------
log "building$( [ $SKIP_TESTS = 1 ] && echo ' (tests skipped)')"
B0=$(date +%s)
(
  # No Kotlin compile daemon: it would stay behind after the build holding about 3 GB.
  cd "$SRC" && exec "$MVN" -B -ntp -q -Dkotlin.compiler.daemon=false ${M2_REPO:+-Dmaven.repo.local=$M2_REPO}     $( [ $SKIP_TESTS = 1 ] && echo -DskipTests ) clean package
) > "$RUN/build.log" 2>&1 &
echo $! > "$RUN/mvn.pid"
wait "$(cat "$RUN/mvn.pid")"; BUILD_RC=$?
rm -f "$RUN/mvn.pid"
BUILD_S=$(( $(date +%s) - B0 ))
TESTS=$(python3 - "$SRC/target/surefire-reports" <<'EOF'
import glob, sys, xml.etree.ElementTree as ET
t = f = 0
for p in glob.glob(sys.argv[1] + '/TEST-*.xml'):
    r = ET.parse(p).getroot()
    t += int(r.get('tests', 0)); f += int(r.get('failures', 0)) + int(r.get('errors', 0))
print(f'{t} tests, {f} failed' if t else 'no unit tests run')
EOF
)
JAR=$(ls "$SRC"/target/ratelog-*.jar 2>/dev/null | grep -v original | head -1)
echo "build|$BUILD_RC|$BUILD_S|$TESTS" > "$RUN/build.result"
if [ $BUILD_RC != 0 ] || [ -z "$JAR" ]; then
  log "BUILD FAILED in ${BUILD_S}s ($TESTS); last lines of build.log:"
  grep -E 'ERROR|FAIL|Tests run:' "$RUN/build.log" | tail -n 15
  echo "EXIT 1"; exit 1
fi
log "build OK in ${BUILD_S}s ($TESTS)"
until docker exec "$PG_NAME" pg_isready -U postgres -q 2>/dev/null; do sleep 1; done

# ---------- 3. the jobs, all at once ----------
run_job() {
  local name=$1 kind=$2 what=$3
  local dir="$RUN/jobs/$name" db="m_${name//-/_}" port
  mkdir -p "$dir/out"
  port=$(cat "$dir/port")
  local j0; j0=$(date +%s)
  docker exec "$PG_NAME" createdb -U postgres "$db" || { echo "fail|createdb|0" > "$dir/result"; return; }
  (
    set -a; [ -f "$ENV_FILE" ] && . "$ENV_FILE"; set +a
    POSTGRES_PORT=$PG_PORT POSTGRES_DB=$db PORT=$port SESSION_COOKIE_SECURE=false \
      exec java -Xmx"$APP_XMX" -XX:+UseSerialGC -jar "$JAR"
  ) > "$dir/app.log" 2>&1 < /dev/null &
  echo $! > "$dir/app.pid"
  local up=0
  # Up = this job's own app says it listens on the port (2026-12-19: two runs at once picked the same free port; the app
  # that lost the race exited, and its job tested the other run's app, which answered /login just the same).
  for _ in $(seq 1 120); do
    grep -q "Tomcat started on port $port " "$dir/app.log" 2>/dev/null \
      && [ "$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:$port/login")" = 200 ] && { up=1; break; }
    kill -0 "$(cat "$dir/app.pid")" 2>/dev/null || break
    sleep 2
  done
  if [ $up != 1 ]; then
    { echo "FAIL setup: the app did not start on port $port"; tail -n 20 "$dir/app.log"; } > "$dir/test.log"
    echo "1|$j0|$(date +%s)" > "$dir/result"
  else
    local cmd
    case "$kind" in
      suite) cmd="node /src/tools/uitest/run.js --base http://127.0.0.1:$port $what ${SUITE:+--suite $SUITE} --out /out" ;;
      taps) cmd="node /src/tools/uitest/webkit-taps.js --base http://127.0.0.1:$port $what --out /out" ;;
      # `--jobs gates --suite avatars` runs only the gates named in --suite (2026-12-19).
      gates) local gates="$what"; [ -n "$SUITE" ] && gates="${SUITE//,/ }"
        cmd="rc=0; for g in $gates; do node /src/tools/uitest/gates/\$g.js --base http://127.0.0.1:$port --out /out/\$g || rc=1; done; exit \$rc" ;;
    esac
    local cname="${NAME_PREFIX}${name}-$RUN_ID"
    echo "$cname" > "$dir/container"
    timeout "$JOB_TIMEOUT" docker run --rm --name "$cname" --network host --shm-size=1g --memory "$CONTAINER_MEM" \
      --user "$(id -u):$(id -g)" -e HOME=/tmp -e NODE_PATH=/deps/node_modules \
      -v "$SRC:/src:ro" -v "$DEPS:/deps:ro" -v "$dir/out:/out" "$PW_IMAGE" \
      bash -c "export CHROME_PATH=\$(ls -d /ms-playwright/chromium-*/chrome-linux*/chrome | head -1); $cmd" > "$dir/test.log" 2>&1
    local rc=$?
    [ $rc = 124 ] && echo "FAIL timeout: the job ran longer than ${JOB_TIMEOUT}s" >> "$dir/test.log"
    docker rm -f -v "$cname" >/dev/null 2>&1
    rm -f "$dir/container"
    echo "$rc|$j0|$(date +%s)" > "$dir/result"
  fi
  local pid; pid=$(cat "$dir/app.pid"); kill "$pid" 2>/dev/null
  for _ in $(seq 1 20); do kill -0 "$pid" 2>/dev/null || break; sleep 0.5; done
  kill -9 "$pid" 2>/dev/null; rm -f "$dir/app.pid"
  docker exec "$PG_NAME" dropdb -U postgres --force "$db" >/dev/null 2>&1
  log "done $name: $(python3 "$SRC/tools/boxmatrix/summary.py" --one "$dir")"
}

mem_avail() { awk '/^MemAvailable/ {print int($2 / 1024)}' /proc/meminfo; }
est_mb() { case "$1" in webkit-*) echo "$MEM_WEBKIT_MB" ;; chrome-*) echo "$MEM_CHROME_MB" ;; *) echo "$MEM_OTHER_MB" ;; esac; }
BUDGET=$(( $(mem_avail) - MEM_RESERVE_MB ))
log "memory: $(mem_avail) MB free, $BUDGET MB for jobs; at most $MAX_PARALLEL at once"
declare -A EST=()   # pid -> memory estimate of a running job
USED=0
QUEUE=("${JOBS[@]}")
WAITED=0
while [ ${#QUEUE[@]} -gt 0 ] || [ ${#EST[@]} -gt 0 ]; do
  for pid in "${!EST[@]}"; do   # reap finished jobs
    if ! kill -0 "$pid" 2>/dev/null; then wait "$pid" 2>/dev/null; USED=$((USED - EST[$pid])); unset "EST[$pid]"; fi
  done
  if [ ${#QUEUE[@]} -gt 0 ]; then
    IFS='|' read -r name kind what <<< "${QUEUE[0]}"
    need=$(est_mb "$name")
    if [ ${#EST[@]} -eq 0 ] || { [ ${#EST[@]} -lt "$MAX_PARALLEL" ] && [ $((USED + need)) -le "$BUDGET" ] \
        && [ "$(mem_avail)" -ge $((need + MEM_RESERVE_MB / 2)) ]; }; then
      mkdir -p "$RUN/jobs/$name"
      echo "$kind" > "$RUN/jobs/$name/kind"
      echo "$what" > "$RUN/jobs/$name/what"
      free_port "$PORT_FROM" > "$RUN/jobs/$name/port"   # a function with a redirect runs in this shell, so TAKEN grows
      log "start $name on :$(cat "$RUN/jobs/$name/port") ($what${SUITE:+; --suite $SUITE})$( [ $WAITED -gt 0 ] && echo ", after waiting ${WAITED}s for memory")"
      run_job "$name" "$kind" "$what" &
      PIDS+=($!)
      EST[$!]=$need
      USED=$((USED + need))
      QUEUE=("${QUEUE[@]:1}")
      WAITED=0
      sleep 2
      continue
    fi
  fi
  sleep 5
  [ ${#QUEUE[@]} -gt 0 ] && WAITED=$((WAITED + 5))
done

# ---------- 4. summary ----------
echo
python3 "$SRC/tools/boxmatrix/summary.py" "$RUN" | tee "$RUN/summary.txt"
RC=${PIPESTATUS[0]}
cleanup
echo "EXIT $RC"
exit "$RC"
