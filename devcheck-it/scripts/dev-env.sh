#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"

if [[ -z "${JAVA_HOME:-}" && -d "/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home" ]]; then
    export JAVA_HOME="/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home"
fi

cd "${REPO_ROOT}"
ACTION="${1:-status}"
PROFILES="dev-env"

if [[ "${ACTION}" == "start" || "${ACTION}" == "restart" ]]; then
    PROFILES="${PROFILES},integration"
fi

exec ./mvnw -B -ntp -pl devcheck-it -am integration-test -P"${PROFILES}" \
    -DskipTests -DskipITs -Dexec.args="$*"
