# Sourced by the shell check scripts: code sign-in against a LOCAL eMe (upstream key sign-in has no passwords).
# eme_login <cookiejar> <email>: asks sendusercode.json for a code, reads it from the local index (root of $ES),
# redeems it on login.json for a cookie session. Admin default: admin.check@testu.local (a local administrator).
ES=${ES:-http://localhost:9200/site_catalog}
eme_login() {
  curl -sf -o /dev/null -X POST "$B/services/authentication/sendusercode.json" --data-urlencode "email=$2" || { echo "FAIL: sendusercode $2" >&2; return 1; }
  curl -sf -o /dev/null -X POST "${ES%/*}/_refresh"  # the new code row is not searchable until the next refresh
  _code=$(curl -sf -G "${ES%/*}/_all/templogincode/_search" --data-urlencode "q=email:\"$2\"" -d size=1 -d sort=date:desc \
    | python3 -c 'import sys,json;h=json.load(sys.stdin)["hits"]["hits"];print(h[0]["_source"]["securitycode"] if h else "")')
  curl -sf -c "$1" "$B/services/authentication/login.json" -H 'Content-Type: application/json' -d "{\"id\":\"$2\",\"templogincode\":\"$_code\"}" \
    | grep -q '"status" *: *"ok"' || { echo "FAIL: code login $2 (is ES=$ES the local eMe index?)" >&2; return 1; }
}
