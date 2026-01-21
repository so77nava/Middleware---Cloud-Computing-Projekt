#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR=".."

OUT_DIR="$ROOT_DIR/build"
LIB_DIR="$ROOT_DIR/libs"
SRC_ROOT="$ROOT_DIR/src"

mkdir -p "$OUT_DIR"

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

SRC_COUNT=$(find "$SRC_ROOT" -name '*.java' | wc -l)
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

CLASS_NAME="$1"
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

TWEET_FILE="$SRC_ROOT/tweets/tweets.dump"
THREAD_PER_TARGETS="4"

if [ "$CLASS_NAME" = "mw.zookeeper.MWZooKeeperServer" ]; then
  CLASSPATH="$CLASSPATH:$SRC_ROOT/zookeeper/log4j2.properties"
fi

if [ "$CLASS_NAME" = "mw.hybridcloud.MWTweetProvider" ]; then
  java -cp "$OUT_DIR:$CLASSPATH" "$CLASS_NAME" "$TWEET_FILE" "$THREAD_PER_TARGETS"
else
  if [ -n "${2:-}" ]; then
    if [ "$CLASS_NAME" = "mw.mapreduce.MWMapReduce" ]; then
     java -cp "$OUT_DIR:$CLASSPATH" "$CLASS_NAME" "$2" "$3" "tmp" "out"
    else
     java -cp "$OUT_DIR:$CLASSPATH" "$CLASS_NAME" "$2"
    fi
  else
    java -cp "$OUT_DIR:$CLASSPATH" "$CLASS_NAME"
  fi
fi
