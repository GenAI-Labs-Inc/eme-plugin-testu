#!/usr/bin/env python3
"""Minsur pilot rules (meeting 2026-12-21) applied through the console's own endpoints, so they match what an admin would set:

- every topic's evaluation: random, 15 questions, pass 80 %, one retake every 2 weeks (336 h), opens after 20 answered
  questions (unlockmode count), "Learn must be complete" off;
- the pilot profile's topic rows: evaluation required, certification valid 12 months (other row fields kept as they are).

Run it on the server itself (code sign-in reads the code from the server's own index):
    ES=http://localhost:9200/site_catalog EME_USER=<admin email> [EME_URL=http://localhost:8080] [ROLE=piloto] python3 minsur_pilot_setup.py [--apply]
Without --apply it only prints what it would change. Idempotent.
"""
import json, os, sys, time, urllib.parse, urllib.request
from http.cookiejar import CookieJar

B = os.environ.get("EME_URL", "http://localhost:8080").rstrip("/") + "/site/mediadb"
ES = os.environ["ES"].rstrip("/")
ROLE = os.environ.get("ROLE", "piloto")
APPLY = "--apply" in sys.argv
BLUEPRINT = {"active": "true", "strategy": "random", "maxquestions": "15", "minpersubtopic": "0", "difficultymix": "proportional",
             "passpercent": "80", "subtopicminpercent": "0", "timerminutes": "0", "retakewaithours": "336", "maxattempts": "0",
             "requirelearncomplete": "false", "unlockmode": "count", "unlockvalue": "20"}
ROW = {"evaluationrequired": True, "validitymonths": 12}

opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(CookieJar()))

def call(method, path, form=None, body=None):
    data = urllib.parse.urlencode(form).encode() if form is not None else (json.dumps(body).encode() if body is not None else None)
    hdr = {"Content-Type": "application/json"} if body is not None else {}
    try:
        with opener.open(urllib.request.Request(B + path, data=data, method=method, headers=hdr), timeout=120) as r:
            return r.status, json.loads(r.read() or b"{}")
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read() or b"{}")

def login(email):
    for attempt in range(5):  # another script signing in as the same admin can consume our code: ask again
        call("POST", "/services/authentication/sendusercode.json", form={"email": email})
        time.sleep(1)
        urllib.request.urlopen(urllib.request.Request(ES.rsplit("/", 1)[0] + "/_refresh", method="POST"))
        q = urllib.parse.urlencode({"q": f'email:"{email}"', "size": 1, "sort": "date:desc"})
        hits = json.load(urllib.request.urlopen(ES.rsplit("/", 1)[0] + "/_all/templogincode/_search?" + q))["hits"]["hits"]
        if hits:
            st, r = call("POST", "/services/authentication/login.json", body={"id": email, "templogincode": hits[0]["_source"]["securitycode"]})
            if st == 200 and (r.get("response") or r).get("status") == "ok":
                return
        time.sleep(2 + attempt)
    sys.exit("login failed for " + email)

login(os.environ["EME_USER"])
BPP = "/services/testu/learn/evaluationblueprint.json"
st, lst = call("GET", BPP)
assert st == 200, (st, lst)
for t in lst["topics"]:
    want = {k: v for k, v in BLUEPRINT.items() if str(t.get(k, "")).lower() != v}
    print(f"evaluation {t['id']} ({t.get('name')}): v{t['version']}", "ok" if not want else f"-> {sorted(want)}")
    if want and APPLY:
        st, r = call("POST", BPP, form={"topicid": t["id"], "expectedversion": str(t["version"]), **BLUEPRINT})
        print("   ", st, r.get("error") or f"saved v{r['topic']['version']}", r.get("pool", "") if st != 200 else "")

st, pr = call("GET", "/services/testu/personas/profiles.json")
prof = next((p for p in pr.get("profiles", []) if p["id"] == ROLE), None)
assert prof, f"profile {ROLE} not found"
rows = prof.get("rows") or prof.get("topics") or []
changed = [r for r in rows if any(r.get(k) != v for k, v in ROW.items())]
print(f"profile {ROLE}: {len(rows)} topic rows,", "ok" if not changed else f"{len(changed)} to set {ROW}")
if changed and APPLY:
    new = [{**{k: r.get(k) for k in ("topic", "requiredlevel", "mandatory", "requiresprevious", "afterfinish", "withindays",
                                      "passpercent", "renewalwindowdays")}, **ROW, "topic": r.get("topic") or r.get("entitytopic")} for r in rows]
    st, r = call("POST", "/services/testu/personas/saveprofile.json",
                 form={"id": ROLE, "name": prof.get("name", ROLE), "rows": json.dumps([{k: ("" if v is None else v) for k, v in x.items()} for x in new])})
    print("   ", st, r.get("error") or "saved")
