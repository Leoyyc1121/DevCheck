#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"

if [[ -z "${JAVA_HOME:-}" && -d "/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home" ]]; then
    export JAVA_HOME="/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home"
fi

cd "${REPO_ROOT}"
ACTION="${1:-status}"

if [[ "${ACTION}" == "start" || "${ACTION}" == "restart" ]]; then
    ./mvnw -B -ntp -pl devcheck-it -am pre-integration-test -Pintegration -DskipTests
else
    ./mvnw -B -ntp -pl devcheck-it -am compile -DskipTests
fi

./mvnw -B -ntp -pl devcheck-it exec:java \
    -Ddevcheck.it.repo.root="${REPO_ROOT}" \
    -Dexec.args="$*"
