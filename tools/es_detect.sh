# Sourced by the check scripts: point ES at THIS server's embedded Elasticsearch. Two local eMe servers take 9200/9201
# in start order, so a fixed port in ~/.eme-local.env goes stale. Keeps $ES when its node lives under this checkout.
_root=$(cd "$(dirname "${BASH_SOURCE:-$0}")/../../.." && pwd)
for _es in "${ES:-}" http://localhost:9200/site_catalog http://localhost:9201/site_catalog; do
  [ -n "$_es" ] || continue
  curl -sf "${_es%/*}/_nodes/settings" 2>/dev/null | grep -q "\"home\":\"$_root/" && { ES=$_es; break; }
done
export ES=${ES:-http://localhost:9200/site_catalog}
