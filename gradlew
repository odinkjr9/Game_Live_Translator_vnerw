#!/usr/bin/env sh
set -eu

DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
APP_BASE_NAME="${0##*/}"
APP_HOME="$DIR"

if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
  JAVACMD="$JAVA_HOME/bin/java"
elif command -v java >/dev/null 2>&1; then
  JAVACMD="java"
else
  echo "ERROR: JAVA_HOME is not set and java was not found in PATH." >&2
  exit 1
fi

GRADLE_JAR="$APP_HOME/gradle/wrapper/gradle-wrapper.jar"
if [ ! -f "$GRADLE_JAR" ]; then
  if command -v gradle >/dev/null 2>&1; then
    (cd "$APP_HOME" && gradle wrapper --gradle-version 8.9 --distribution-type bin --no-daemon >/dev/null)
  fi
fi

if [ -f "$GRADLE_JAR" ]; then
  exec "$JAVACMD" -Xmx1536m -Dfile.encoding=UTF-8 -classpath "$GRADLE_JAR" org.gradle.wrapper.GradleWrapperMain "$@"
elif command -v gradle >/dev/null 2>&1; then
  exec gradle --no-daemon "$@"
else
  echo "ERROR: gradle-wrapper.jar not found and system gradle is unavailable." >&2
  exit 1
fi
