#!/usr/bin/env bash
set -euo pipefail

if [ "$#" -ne 1 ]; then
  echo "usage: ./run.sh <path-to-input-file>" >&2
  exit 64
fi

INPUT="$1"
case "$INPUT" in
  /*) ;;
  *) INPUT="$PWD/$INPUT" ;;
esac

cd "$(dirname "$0")"
mvn -q -B -DskipTests package 1>&2
exec java -jar target/ledger.jar "$INPUT"
