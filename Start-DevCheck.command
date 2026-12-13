#!/bin/sh
# Finder (.command) and POSIX terminals. Resolve paths from this script, not the caller.
set -eu
cd "$(dirname "$0")"
echo '[DevCheck] Preparing the real workspace. Keep this window open.'
candidate() {
    [ -x "$1/bin/javac" ] && [ -x "$1/bin/java" ] || return 1
    major=$("$1/bin/java" -version 2>&1 | awk -F '"' '/version "/ {split($2,a,"[.-]"); print a[1]; exit}')
    [ "${major:-0}" -ge 21 ] 2>/dev/null || return 1
    JAVA_HOME=$1
    export JAVA_HOME
}
find_jdk() {
    if [ -n "${JAVA_HOME:-}" ] && candidate "$JAVA_HOME"; then return; fi
    if [ -x /usr/libexec/java_home ]; then
        home=$(/usr/libexec/java_home -v '21+' 2>/dev/null || true)
        if [ -n "$home" ] && candidate "$home"; then return; fi
    fi
    home=$(java -XshowSettings:properties -version 2>&1 | sed -n 's/^[[:space:]]*java.home = //p' | head -n 1)
    if [ -n "$home" ] && candidate "$home"; then return; fi
    for home in "$HOME"/.jdks/* "$HOME"/.sdkman/candidates/java/current /usr/lib/jvm/* /Library/Java/JavaVirtualMachines/*/Contents/Home; do
        if candidate "$home"; then return; fi
    done
    echo 'DevCheck needs JDK 21 or newer. Set JAVA_HOME to a JDK and retry.' >&2
    exit 1
}
find_jdk
# Finder starts with a minimal PATH. Include common Docker Desktop/Homebrew locations.
export PATH="$JAVA_HOME/bin:$PATH:/usr/local/bin:/opt/homebrew/bin:$HOME/.docker/bin:/Applications/Docker.app/Contents/Resources/bin"
unset DEV_CHECK_SESSION_SECRET
(
    unset DEV_CHECK_MODEL_KEY DEV_CHECK_MODEL_PROFILE
    exec sh ./mvnw -q -B -ntp -pl devcheck-it,devcheck-desktop -am pre-integration-test -Plauncher,integration,desktop -DskipTests -Ddc.prepare=true
)
exec "$JAVA_HOME/bin/java" -cp 'devcheck-it/target/classes:devcheck-it/target/launcher-lib/*' edu.devcheck.it.env.DevCheckRuntimeHarness launch
