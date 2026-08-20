#!/usr/bin/env bash
set -euo pipefail

if [ "$#" -ne 1 ]; then
  echo "usage: ./run.sh <path-to-input-file>" >&2
  exit 64
fi

cd "$(dirname "$0")"

if [ -x ./mvnw ]; then MVN=./mvnw; else MVN=mvn; fi
"$MVN" -q -DskipTests package 1>&2

exec java -jar target/ledger.jar "$1"
