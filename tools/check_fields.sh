#!/bin/sh
. "$(dirname "$0")/es_detect.sh"
# Fields of Task 1 are known to the server: a search on each new searchtype answers (0 hits is fine, 404/500 is not).
set -eu
ES=${ES:-http://localhost:9200/site_catalog}
for t in tutordaily usageevent tutorquestion; do
  n=$(curl -sf -X POST "$ES/_search?size=0" -H 'Content-Type: application/json' -d "{\"query\":{\"term\":{\"_type\":\"$t\"}}}" | python3 -c 'import sys,json;print(json.load(sys.stdin)["hits"]["total"])')
  echo "$t: $n rows"
done
B=${EME_BASE:-http://localhost:8080/site/mediadb}; J=$(mktemp); trap 'rm -f "$J"' EXIT
. "$(dirname "$0")/eme_login.sh"; eme_login "$J" "${EME_USER:-admin.check@testu.local}"
curl -sf -b "$J" "$B/services/testu/personas/me.json" | python3 -c 'import sys,json; d=json.load(sys.stdin); assert d["role"] in ("orgadmin","administrator"), d; print("admin is", d["role"], "perms", len(d["permissions"]))'
