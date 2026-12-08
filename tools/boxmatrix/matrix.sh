#!/usr/bin/env bash
# The full test matrix on a Linux box over SSH (2026-12-07; docs/testing.md "Full matrix on the Linux box"). From the repo
# (Git Bash on Windows, or any bash with ssh, git, tar and gzip):
#
#   RATELOG_BOX=<ssh host> tools/boxmatrix/matrix.sh [--skip-tests] [--jobs a,b] [--suite x,y] [--fetch fails|all|none]
#
# 1. Ships the working tree as `git add -A` would see it (tracked and new files, ignored ones left out, LF line endings;
#    your own index is not touched) to <box dir>/runs/<id>/src. Nothing is pushed anywhere.
# 2. Starts tools/boxmatrix/box-side.sh there in the background (nohup, a time limit, a final "EXIT <code>" line): it builds
#    the jar (all unit tests unless --skip-tests) and runs every job in parallel, each with its own app and database.
# 3. Polls its log with short SSH calls and prints the progress and the summary table; Ctrl-C stops the run on the box
#    (which then cleans up after itself).
# 4. Copies the logs, the failure screenshots and the tap / gate screenshots to tools/uitest/screenshots/box-<id>/
#    (--fetch all: every screenshot; none: nothing) and exits with the run's code (non-zero on any failure).
#
# Env: RATELOG_BOX (ssh host, required), RATELOG_BOX_DIR (folder on the box, relative to its home; default ratelog-matrix).
set -u
BOX="${RATELOG_BOX:-}"
BOX_DIR="${RATELOG_BOX_DIR:-ratelog-matrix}"
FETCH=fails
TOTAL_LIMIT=4200
REMOTE_ARGS=()
usage() { sed -n '2,20p' "$0" | sed 's/^# \{0,1\}//'; }
while [ $# -gt 0 ]; do
  case "$1" in
    --skip-tests) REMOTE_ARGS+=(--skip-tests) ;;
    --jobs|--suite) [ $# -ge 2 ] || { echo "$1 needs a value"; exit 2; }; REMOTE_ARGS+=("$1" "$2"); shift ;;
    --fetch) FETCH="${2:-}"; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "unknown argument $1"; usage; exit 2 ;;
  esac
  shift
done
[ -n "$BOX" ] || { echo "set RATELOG_BOX to the box's ssh host (see docs/testing.md)"; exit 2; }
[[ "$BOX_DIR" =~ ^[A-Za-z0-9._/-]+$ ]] || { echo "RATELOG_BOX_DIR may only hold letters, digits, . _ / -"; exit 2; }
[[ "$FETCH" =~ ^(fails|all|none)$ ]] || { echo "--fetch is fails, all or none"; exit 2; }
for a in "${REMOTE_ARGS[@]}"; do [[ "$a" =~ ^[A-Za-z0-9,._-]+$ ]] || { echo "bad argument: $a"; exit 2; }; done

SSH=(ssh -o BatchMode=yes -o ConnectTimeout=20 -o ServerAliveInterval=15 "$BOX")
ROOT="$(git rev-parse --show-toplevel)" || exit 2
cd "$ROOT" || exit 2
RUN_ID="$(date +%Y%m%d-%H%M%S)"
RUN="$BOX_DIR/runs/$RUN_ID"
T0=$(date +%s)
since() { local s=$(( $(date +%s) - $1 )); printf '%dm%02ds' $((s / 60)) $((s % 60)); }

# ---------- 1. ship ----------
IDX="$(git rev-parse --git-dir)/boxmatrix-index-$$"
cp "$(git rev-parse --git-path index)" "$IDX" 2>/dev/null || : > "$IDX"
GIT_INDEX_FILE="$IDX" git -c core.safecrlf=false add -A && TREE=$(GIT_INDEX_FILE="$IDX" git write-tree)
rm -f "$IDX"
[ -n "${TREE:-}" ] || { echo "could not snapshot the working tree"; exit 2; }
echo "shipping $(git rev-parse --short HEAD)$(git -c core.safecrlf=false diff --quiet HEAD 2>/dev/null && echo '' || echo ' + uncommitted changes') to $BOX:$RUN"
git -c core.autocrlf=false archive --format=tar "$TREE" | gzip -1 \
  | "${SSH[@]}" "mkdir -p '$RUN/src' && tar -xzf - -C '$RUN/src'" || { echo "shipping failed"; exit 2; }
echo "shipped in $(since "$T0")"

# ---------- 2. start ----------
# `cd` on its own: in `cd x && nohup ... &` the whole list goes to the background and its shell keeps the SSH session open.
"${SSH[@]}" "cd '$RUN' || exit 1; nohup timeout -k 120 $TOTAL_LIMIT bash src/tools/boxmatrix/box-side.sh . ${REMOTE_ARGS[*]} > matrix.log 2>&1 < /dev/null & echo \$! > '$RUN/matrix.pid'" \
  || { echo "could not start the run"; exit 2; }

STOPPED=0
stop_remote() {
  [ "$STOPPED" = 1 ] && exit 130
  STOPPED=1
  echo; echo "stopping the run on the box (it cleans up after itself)..."
  "${SSH[@]}" "kill \$(cat '$RUN/matrix.pid') 2>/dev/null" || true
}
trap stop_remote INT TERM

# ---------- 3. follow ----------
SEEN=0
RC=""
MISSES=0
while [ -z "$RC" ]; do
  sleep 15
  # Only complete lines; then "@@ <lines> <alive>".
  OUT=$("${SSH[@]}" "f='$RUN/matrix.log'; n=\$(wc -l < \"\$f\" 2>/dev/null || echo 0); tail -n +$((SEEN + 1)) \"\$f\" 2>/dev/null | head -n \$((n - $SEEN)); kill -0 \$(cat '$RUN/matrix.pid' 2>/dev/null) 2>/dev/null && a=1 || a=0; echo \"@@ \$n \$a\"") || { MISSES=$((MISSES + 1)); [ $MISSES -lt 8 ] && continue; echo "lost the box"; exit 3; }
  MISSES=0
  META=$(printf '%s\n' "$OUT" | tail -n 1)
  BODY=$(printf '%s\n' "$OUT" | sed '$d')
  [ -n "$BODY" ] && printf '%s\n' "$BODY"
  read -r _ N ALIVE <<< "$META"
  SEEN=${N:-$SEEN}
  RC=$(printf '%s\n' "$BODY" | sed -n 's/^EXIT \([0-9]*\).*/\1/p' | tail -n 1)
  if [ -z "$RC" ] && [ "${ALIVE:-1}" = 0 ]; then
    sleep 2
    RC=$("${SSH[@]}" "sed -n 's/^EXIT \([0-9]*\).*/\1/p' '$RUN/matrix.log' | tail -n 1")
    [ -n "$RC" ] || { echo "the run on the box ended without an EXIT line (see $BOX:$RUN/matrix.log)"; RC=3; }
  fi
done

# ---------- 4. fetch ----------
LOCAL="$ROOT/tools/uitest/screenshots/box-$RUN_ID"
if [ "$FETCH" != none ]; then
  mkdir -p "$LOCAL"
  if [ "$FETCH" = all ]; then PICK="find . -path ./src -prune -o -type f -print"
  else PICK="find . -path ./src -prune -o -type f \( -name '*.log' -o -name '*.txt' -o -name '*.result' -o -name '*FAIL*.png' -o -path './jobs/taps/*' -o -path './jobs/gates/*' \) -print"
  fi
  "${SSH[@]}" "cd '$RUN' && $PICK | grep -v '/app.pid$' | tar -czf - -T -" | tar -xzf - -C "$LOCAL" \
    && echo "logs and screenshots: $LOCAL" || echo "could not fetch the results (they stay on the box in $RUN)"
fi
echo "wall time $(since "$T0") (box run $RUN_ID, exit $RC)"
exit "$RC"
