#!/bin/sh
# Pure server checks against THIS worktree's code: compiles code/ into a temp dir ahead of the main server's build, then runs tools/<Name>.java.
# Usage: sh tools/wcheck.sh LearningEngineCheck [OtherCheck ...]
set -eu
ROOT=/Users/DSANJORGE/Code/EMEGenAILabs/eme-server-minsur
HERE=$(cd "$(dirname "$0")" && pwd)
LIBS="$(find "$ROOT/plugins/system/lib" "$ROOT/plugins/finder/lib" "$ROOT/plugins/community/lib" "$ROOT/tomcat/lib" -type f -name '*.jar' | tr '\n' ':')"
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
javac -nowarn -d "$OUT" -cp "$ROOT/build:$LIBS" $(find "$HERE/../code" -name '*.java')
for n in "$@"; do
	java -cp "$OUT:$ROOT/build:$LIBS" "$HERE/$n.java"
done
