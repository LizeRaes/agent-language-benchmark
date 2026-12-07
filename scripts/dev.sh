#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

if [[ -d "/Users/lize/Library/Java/JavaVirtualMachines/openjdk-25/Contents/Home" ]]; then
  export JAVA_HOME="${JAVA_HOME:-/Users/lize/Library/Java/JavaVirtualMachines/openjdk-25/Contents/Home}"
fi

mkdir -p data
echo "Backend: http://localhost:8080/api  Frontend dev: http://localhost:5173"
mvn -q spring-boot:run &
BACK_PID=$!
trap 'kill $BACK_PID 2>/dev/null || true' EXIT
(cd frontend && npm install && npm run dev)
