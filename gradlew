#!/usr/bin/env sh
set -e
GRADLE_VERSION="6.8.3"
GRADLE_HOME="$HOME/.gradle-dist/gradle-$GRADLE_VERSION"
if [ ! -x "$GRADLE_HOME/bin/gradle" ]; then
  mkdir -p "$HOME/.gradle-dist"
  curl -fsSL "https://services.gradle.org/distributions/gradle-${GRADLE_VERSION}-bin.zip" -o /tmp/gradle.zip
  unzip -q /tmp/gradle.zip -d "$HOME/.gradle-dist"
  rm -f /tmp/gradle.zip
fi
exec "$GRADLE_HOME/bin/gradle" "$@"
