#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

PORT="${PORT:-8080}"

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

echo "Building dashboard…"
(cd frontend && npm run build)

mkdir -p data

echo
echo "Agentic Language Benchmark"
echo "  Dashboard:     http://localhost:${PORT}"
echo "  Live monitor:  http://localhost:${PORT}/live"
echo "  API health:    http://localhost:${PORT}/api/health"
echo

if [[ "${PORT}" != "8080" ]]; then
  exec mvn -q spring-boot:run -Dspring-boot.run.arguments="--server.port=${PORT}"
fi
exec mvn -q spring-boot:run
