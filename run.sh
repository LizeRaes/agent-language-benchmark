#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

PORT="${PORT:-8085}"

pick_java() {
  if [[ -n "${JAVA_HOME:-}" && -x "${JAVA_HOME}/bin/java" ]]; then
    return
  fi
  if command -v /usr/libexec/java_home >/dev/null 2>&1; then
    local home
    home="$(/usr/libexec/java_home -v 25 2>/dev/null || /usr/libexec/java_home 2>/dev/null || true)"
    if [[ -n "${home}" && -x "${home}/bin/java" ]]; then
      export JAVA_HOME="${home}"
      return
    fi
  fi
  local candidate
  for candidate in \
      "${HOME}/Library/Java/JavaVirtualMachines/"*/Contents/Home \
      /Library/Java/JavaVirtualMachines/*/Contents/Home
  do
    if [[ -x "${candidate}/bin/java" ]]; then
      export JAVA_HOME="${candidate}"
      return
    fi
  done
}

need() {
  if ! command -v "$1" >/dev/null 2>&1; then
    echo "Missing required command: $1" >&2
    exit 1
  fi
}

pick_java
if [[ -n "${JAVA_HOME:-}" ]]; then
  export PATH="${JAVA_HOME}/bin:${PATH}"
fi

need java
need mvn
need npm
need git

echo "Using Java: $(java -version 2>&1 | head -1)"
echo "Using Maven: $(mvn -v | head -1)"
echo "Using Node: $(node -v 2>/dev/null || echo 'not found (frontend still needs Node to build)')"

if [[ ! -f .env && -f .env.example ]]; then
  echo "No .env file found. Copy .env.example to .env if you want API keys loaded from a file."
fi

if lsof -nP -iTCP:"${PORT}" -sTCP:LISTEN >/dev/null 2>&1; then
  echo "Port ${PORT} is already in use. Stop that process or set PORT=... and retry." >&2
  lsof -nP -iTCP:"${PORT}" -sTCP:LISTEN || true
  exit 1
fi

if [[ ! -d frontend/node_modules ]]; then
  echo "Installing frontend dependencies…"
  (cd frontend && npm install)
fi

runtime="$(mktemp -d "${TMPDIR:-/tmp}/alb-dashboard.XXXXXXXX")"
trap 'rm -rf -- "$runtime"' EXIT

echo "Building dashboard…"
(cd frontend && npm run build -- --outDir "$runtime/frontend")
mvn -q -DskipTests "-Dalb.build.directory=$runtime/build" package
dashboard_jars=("$runtime/build/"*.jar)
if [[ ${#dashboard_jars[@]} -ne 1 || ! -f "${dashboard_jars[0]}" ]]; then
  echo "Expected one dashboard JAR in $runtime/build." >&2
  exit 1
fi

mkdir -p data

echo
echo "Agentic Language Benchmark"
echo "  Dashboard:     http://localhost:${PORT}"
echo "  Live monitor:  http://localhost:${PORT}/live"
echo "  API health:    http://localhost:${PORT}/api/health"
echo

export ALB_FRONTEND_DIR="${ALB_FRONTEND_DIR:-$runtime/frontend}"
java -jar "${dashboard_jars[0]}" "--server.port=$PORT" "$@" &
dashboard_pid=$!
stop_dashboard() {
  kill -TERM "$dashboard_pid" 2>/dev/null || true
  wait "$dashboard_pid" 2>/dev/null || true
  exit "$1"
}
trap 'stop_dashboard 130' INT
trap 'stop_dashboard 143' TERM
wait "$dashboard_pid"
