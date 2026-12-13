#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"

if [[ -z "${JAVA_HOME:-}" && -d "/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home" ]]; then
    export JAVA_HOME="/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home"
fi

cd "${REPO_ROOT}"
ACTION="${1:-status}"
PROFILES="launcher"
if [[ "$ACTION" == "start" || "$ACTION" == "restart" ]]; then
    PROFILES="launcher,integration"
fi
unset DEV_CHECK_SESSION_SECRET
(
    unset DEV_CHECK_MODEL_KEY DEV_CHECK_MODEL_PROFILE
    exec ./mvnw -B -ntp -pl devcheck-it -am pre-integration-test -P"$PROFILES" -DskipTests
)
sep=:
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) sep=';' ;; esac
java_bin=java
if [[ -n "${JAVA_HOME:-}" ]]; then java_bin="$JAVA_HOME/bin/java"; fi
exec "$java_bin" -cp "devcheck-it/target/classes${sep}devcheck-it/target/launcher-lib/*" edu.devcheck.it.env.DevCheckRuntimeHarness "$@"
