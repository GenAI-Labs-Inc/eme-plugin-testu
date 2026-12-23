#!/bin/sh
. "$(dirname "$0")/es_detect.sh"
# Regression check for setrole.json: the new role must be visible to the target
# user on their next login without a Tomcat restart (profile cache bug, 06-09).
# Usage: [EME_USER=<local admin email>] TARGET=<local user email> ./tools/check_setrole.sh   (code sign-in, ES = local eMe index)
# Leaves the target with its original role. Logging in as TARGET ends any open session it has.
set -eu
B=${EME_BASE:-http://localhost:8080/site/mediadb}
A=$(mktemp); T=$(mktemp); trap 'rm -f "$A" "$T"' EXIT
. "$(dirname "$0")/eme_login.sh"
login() { eme_login "$1" "$2"; }  # $3 (a password) is ignored: code sign-in
role() { rm -f "$T"; login "$T" "$TARGET"; curl -sf -b "$T" "$B/services/testu/personas/me.json" | python3 -c 'import sys,json; print(json.load(sys.stdin)["role"])'; }
setrole() { curl -sf -b "$A" -X POST "$B/services/testu/personas/setrole.json" -d "userid=$TARGET&role=$1" >/dev/null; }

login "$A" "${EME_USER:-admin.check@testu.local}"
orig=$(role)
new=$([ "$orig" = orgadmin ] && echo manager || echo orgadmin)
setrole "$new"; seen=$(role)
setrole "$orig"; back=$(role)
[ "$seen" = "$new" ] && [ "$back" = "$orig" ] && echo "ok: $orig -> $new -> $orig visible without restart" \
  || { echo "FAIL: set $new, next login saw '$seen'; restored $orig, saw '$back'"; exit 1; }
