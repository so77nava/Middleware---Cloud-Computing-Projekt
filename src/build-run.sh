#!/usr/bin/env bash
set -euo pipefail

# Absoluter Pfad zum Ordner, in dem dieses Script liegt
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

# Projekt-Root: zwei Ebenen über src/mw/
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"

OUT_DIR="$ROOT_DIR/build"
LIB_DIR="$ROOT_DIR/libs"
SRC_ROOT="$ROOT_DIR/src"

mkdir -p "$OUT_DIR"

# --- Ensure javac exists (early failure with clear message) ---
if ! command -v javac >/dev/null 2>&1; then
  echo "ERROR: 'javac' wurde nicht gefunden. Bitte JDK installieren oder JAVA_HOME/PATH setzen."
  echo "Check: command -v javac"
  exit 1
fi

CLASSPATH=""
if [ -d "$LIB_DIR" ]; then
  CLASSPATH="$LIB_DIR/*"

  if [ -d "$LIB_DIR/aws-java-sdk-2.28.21" ]; then
    CLASSPATH="$CLASSPATH:$LIB_DIR/aws-java-sdk-2.28.21/*"
  fi

  if [ -d "$LIB_DIR/openstack4j-3.12" ]; then
    CLASSPATH="$CLASSPATH:$LIB_DIR/openstack4j-3.12/*"
  fi
fi

SRC_COUNT=$(find "$SRC_ROOT" -name '*.java' | wc -l | tr -d ' ')
if [ "$SRC_COUNT" -eq 0 ]; then
  echo "No Java sources found in $SRC_ROOT"
  exit 1
fi

if [ -n "$CLASSPATH" ]; then
  echo "Compiling with external jars in $LIB_DIR"
  find "$SRC_ROOT" -name '*.java' -print0 | xargs -0 javac -d "$OUT_DIR" -classpath "$CLASSPATH"
else
  echo "Compiling without external jars"
  find "$SRC_ROOT" -name '*.java' -print0 | xargs -0 javac -d "$OUT_DIR"
fi

echo "Build completed. Classes are in $OUT_DIR"

# ------------------------------------------------------------
# Argument Parsing
# ------------------------------------------------------------
if [ -z "${1:-}" ]; then
  echo "Usage: $0 <FullyQualifiedClassName> [args...]"
  echo "Example MapReduce:"
  echo "  $0 mw.mapreduce.MWMapReduce friendsort test/mr/num_friends.list test/mr/tmp/friendsort test/mr/out/friendsort --mappers 4 --reducers 2"
  exit 1
fi

CLASS_NAME="$1"
shift || true

# ------------------------------------------------------------
# Existing environment hooks (falls genutzt)
# ------------------------------------------------------------
if [ "$CLASS_NAME" = "mw.client.MWRegistryClient" ]; then
  # shellcheck disable=SC2046
  export $(cat "$ROOT_DIR/registry.env" | xargs)
fi

if [ "$CLASS_NAME" = "mw.hybridcloud.MWCloudController" ]; then
  # shellcheck disable=SC2046
  export $(cat "$ROOT_DIR/registry.env" | xargs)
  # shellcheck disable=SC2046
  export $(cat "$ROOT_DIR/os.env" | xargs)
fi

# ------------------------------------------------------------
# Special case: TweetProvider (dein ursprüngliches Verhalten)
# ------------------------------------------------------------
TWEET_FILE="$SRC_ROOT/tweets/tweets.dump"
THREAD_PER_TARGETS="4"

if [ "$CLASS_NAME" = "mw.hybridcloud.MWTweetProvider" ]; then
  java -cp "$OUT_DIR:$CLASSPATH" "$CLASS_NAME" "$TWEET_FILE" "$THREAD_PER_TARGETS"
  exit 0
fi

# ------------------------------------------------------------
# Special case: MapReduce Driver
#   build-run.sh mw.mapreduce.MWMapReduce <app> <infile> <tmpprefix> <outprefix> [--mappers N] [--reducers M]
# ------------------------------------------------------------
if [ "$CLASS_NAME" = "mw.mapreduce.MWMapReduce" ]; then
  if [ $# -lt 4 ]; then
    echo "Error: MWMapReduce requires: <app> <infile> <tmpprefix> <outprefix> [--mappers N] [--reducers M]"
    exit 1
  fi

  APP="$1"; shift
  INFILE="$1"; shift
  TMPPREFIX="$1"; shift
  OUTPREFIX="$1"; shift

  MAPPERS="${MW_MAPPERS:-4}"
  REDUCERS="${MW_REDUCERS:-2}"

  while [ $# -gt 0 ]; do
    case "$1" in
      --mappers) shift; MAPPERS="${1:-}"; shift || true ;;
      --reducers) shift; REDUCERS="${1:-}"; shift || true ;;
      *)
        echo "Unknown option for MWMapReduce: $1"
        echo "Allowed: --mappers N --reducers M"
        exit 1
        ;;
    esac
  done

  if ! [[ "$MAPPERS" =~ ^[0-9]+$ ]] || [ "$MAPPERS" -le 0 ]; then
    echo "Error: --mappers must be a positive integer"
    exit 1
  fi
  if ! [[ "$REDUCERS" =~ ^[0-9]+$ ]] || [ "$REDUCERS" -le 0 ]; then
    echo "Error: --reducers must be a positive integer"
    exit 1
  fi

  mkdir -p "$(dirname "$TMPPREFIX")" || true
  mkdir -p "$(dirname "$OUTPREFIX")" || true

  echo "Running MWMapReduce:"
  echo "  app      = $APP"
  echo "  infile   = $INFILE"
  echo "  tmpprefix= $TMPPREFIX"
  echo "  outprefix= $OUTPREFIX"
  echo "  mappers  = $MAPPERS"
  echo "  reducers = $REDUCERS"

  java -Dmw.mappers="$MAPPERS" -Dmw.reducers="$REDUCERS" \
    -cp "$OUT_DIR:$CLASSPATH" \
    "$CLASS_NAME" "$APP" "$INFILE" "$TMPPREFIX" "$OUTPREFIX"

  exit 0
fi

# ------------------------------------------------------------
# Default launcher: pass through all remaining args
# ------------------------------------------------------------
java -cp "$OUT_DIR:$CLASSPATH" "$CLASS_NAME" "$@"
