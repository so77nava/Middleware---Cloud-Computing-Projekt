#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR=".."

OUT_DIR="$ROOT_DIR/aufgabe1/build/"
LIB_DIR="$ROOT_DIR/libs"
SRC_ROOT="$ROOT_DIR/aufgabe1"

mkdir -p "$OUT_DIR"

CLASSPATH=""
if [ -d "$LIB_DIR" ]; then
  for jar in "$LIB_DIR"/*.jar; do
    [ -e "$jar" ] || continue
    if [ -z "$CLASSPATH" ]; then
      CLASSPATH="$jar"
    else
      CLASSPATH="$CLASSPATH:$jar"
    fi
  done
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
  export MW_REG_USER=qi74wiqe
  export MW_REG_PASS=uinpvnewio
fi
java -cp "build:$LIB_DIR/*" "$CLASS_NAME"
