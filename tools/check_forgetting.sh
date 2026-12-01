#!/bin/sh
# Forgetting model, readiness wiring (spec docs/superpowers/specs/2026-11-30-forgetting-model-design.md section 6): pure ForgettingCheck,
# then server checks against a local eMe as the test learner forget.check@testu.local and the test manager forget.mgr@testu.local.
# LOCAL ONLY (refuses any other host). Asserts: state.json topics carry percenttoday/bandtoday/freshness/forgettingk and readinessvisible;
# person.json required topics carry upkeep/upkeepreason/freshness/percenttoday and risk.returnday; a seeded return (one finished Daily
# Challenge 8 days ago, nothing since) plus a wrong answer today below the required level gives upkeep action/a in person.json and
# upkeep.json; upkeep.json refuses the learner and answers the manager; testu_readiness_alerts=off -> no action rows and readinessvisible
# false; an invalid testu_retention_target still answers 200. Backdated tutoranswer/dailychallengeset rows are written directly.
# Every row it writes (the learner's tutoranswer, dailychallengeset, learningsession, tutormastery, tutordaily, streakprotector,
# learnerbadge..., topicrequirement fcheck-r1) is deleted at the end; every catalog setting it touches is put back as it was (a missing row
# is deleted again); both test users are left disabled, with a fresh random password each run.
# Admin credentials are required: EME_USER / EME_PASSWORD (no default).
# Usage: EME_USER=... EME_PASSWORD=... plugins/testu/tools/check_forgetting.sh   (from the server root; EME_BASE / ES override the local URLs)
set -eu
ROOT=$(cd "$(dirname "$0")/../../.." && pwd)
CP="$ROOT/build:$(find "$ROOT/plugins/system/lib" "$ROOT/plugins/finder/lib" "$ROOT/plugins/community/lib" "$ROOT/tomcat/lib" -type f -name '*.jar' | tr '\n' ':')"
java -cp "$CP" "$ROOT/plugins/testu/tools/ForgettingCheck.java"
exec python3 - "$@" <<'PY'
import datetime, json, os, secrets, sys, urllib.error, urllib.request
from http.cookiejar import CookieJar
from urllib.parse import quote, urlencode, urlparse

B = os.environ.get("EME_BASE", "http://localhost:8080/site/mediadb")
ES = os.environ.get("ES", "http://localhost:9200/site_catalog")
for u in (B, ES):
    if urlparse(u).hostname not in ("localhost", "127.0.0.1"):
        sys.exit(f"refusing non-local host: {u}")
if not os.environ.get("EME_USER") or not os.environ.get("EME_PASSWORD"):
    sys.exit("set EME_USER and EME_PASSWORD (a local admin) to run the server checks")
USER, PASSWORD = "forget.check@testu.local", "Fc9-" + secrets.token_urlsafe(24)  # per run, never reused
MGR, MGR_PASSWORD = "forget.mgr@testu.local", "Fm9-" + secrets.token_urlsafe(24)
JOBROLE, REQ = "fcheck", "fcheck-r1"
FAILS = []
UTC = datetime.timezone.utc
LEARN = "/services/testu/learn/"
AN = "/services/testu/analytics/"


def session():
    return urllib.request.build_opener(urllib.request.HTTPCookieProcessor(CookieJar()))


def call(op, method, path, body=None, form=None, base=B):
    data, headers = None, {}
    if body is not None:
        data, headers = json.dumps(body).encode(), {"Content-Type": "application/json"}
    elif form is not None:
        data, headers = urlencode(form).encode(), {"Content-Type": "application/x-www-form-urlencoded"}
    req = urllib.request.Request(base + path, data=data, method=method, headers=headers)
    try:
        with op.open(req, timeout=300) as r:
            raw = r.read()
            status = r.status
    except urllib.error.HTTPError as e:
        raw, status = e.read(), e.code
    try:
        return status, json.loads(raw)
    except ValueError:
        return status, raw


def ok(name, cond, detail=""):
    print(("ok: " if cond else "FAIL: ") + name + ("" if cond else f" -> {str(detail)[:600]}"))
    if not cond:
        FAILS.append(name)


def must(what, res):
    if res[0] // 100 != 2:
        raise SystemExit(f"{what} failed: HTTP {res[0]} {str(res[1])[:300]}")
    return res[1]


def login(user, password):
    op = session()
    st, body = call(op, "POST", "/services/authentication/login.json", body={"id": user, "password": password})
    if st != 200 or body.get("response", {}).get("status") != "ok":
        raise SystemExit(f"login {user} failed: {st} {body}")
    return op


admin = login(os.environ["EME_USER"], os.environ["EME_PASSWORD"])
es = session()
NOW = datetime.datetime.now(UTC)
TODAY = NOW.date()  # org zone forced to UTC below
counter = [0]


def iso(dt):
    return dt.astimezone(UTC).strftime("%Y-%m-%dT%H:%M:%S.000Z")


def refresh():
    call(es, "POST", "/_refresh", body={}, base=ES)


def es_ids(table, query):
    refresh()
    st, res = call(es, "POST", f"/{table}/_search", body={"size": 10000, "query": query, "_source": False}, base=ES)
    return [h["_id"] for h in res.get("hits", {}).get("hits", [])] if st == 200 else []


def es_doc(table, rid):
    refresh()
    st, raw = call(es, "GET", f"/{table}/{quote(rid, safe='')}", base=ES)
    return raw.get("_source") if st == 200 and raw.get("found") else None


def delete_rows(table, ids):
    for i in ids:
        call(admin, "DELETE", f"/services/lists/data/{table}/{quote(i)}.json")


def put_row(table, rid, body):
    must(f"{table} {rid}", call(admin, "PUT", f"/services/lists/data/{table}/{quote(rid)}.json", body=dict(body, id=rid)))


def usersave(user, field, value):
    must(f"usersave {user} {field}", call(admin, "POST", "/services/authentication/usersave.json", form={"username": user, "field": field, field + "value": value}))


def ensure_user(user, password, first, role):
    users = must("users.json", call(admin, "GET", "/services/testu/personas/users.json"))["users"]
    existing = next((u for u in users if u["id"] == user), None)
    if existing is None:
        must(f"createuser {user}", call(admin, "POST", "/services/testu/personas/createuser.json", form={"email": user, "firstName": first, "lastName": "Check", "role": role}))
    elif not existing["enabled"]:
        usersave(user, "enabled", "true")
    usersave(user, "password", password)


# ---------------------------------------------------------------- settings: snapshot, set, restore
SETTINGS = ["testu_timezone", "testu_streak_since", "testu_restdays", "testu_catchup_mindays", "testu_readiness_alerts", "testu_readiness_graceday",
            "testu_readiness_scope", "testu_retention_target", "testu_freshness_margin"]
PRIOR = {sid: (es_doc("catalogsettings", sid) or {}).get("value") for sid in SETTINGS}


def setting(sid, value):
    """Sets a catalog setting (None deletes the row)."""
    if value is None:
        call(admin, "DELETE", f"/services/lists/data/catalogsettings/{quote(sid)}.json")
    else:
        must(f"setting {sid}", call(admin, "PUT", f"/services/lists/data/catalogsettings/{quote(sid)}.json", body={"id": sid, "name": sid, "value": value}))


def restore_settings():
    for sid, v in PRIOR.items():
        setting(sid, v)


# ---------------------------------------------------------------- the learner's rows
USER_TABLES = ("tutoranswer", "tutorexposure", "dailychallengeset", "learningsession", "tutormastery", "tutordaily", "subtopicunlock",
               "streakpause", "learnershift", "streakprotector", "learnerbadge")


def wipe_user_rows():
    for t in USER_TABLES:
        delete_rows(t, es_ids(t, {"term": {"user": USER}}))


def seed_answer(q, sec, correct, mode, at, conf="confident"):
    counter[0] += 1
    put_row("tutoranswer", f"fcheck-a-{counter[0]}", {"user": USER, "entityquestion": q, "iscorrect": "true" if correct else "false",
                                                    "answerconfidence": conf, "mode": mode, "hintlevel": "0", "datecreated": iso(at), "componentsection": sec})


def seed_done(day):
    """A finished Daily Challenge on org day `day`: a one-question set plus a correct answer made after the set was created."""
    created = datetime.datetime.combine(day, datetime.time(6), UTC)
    put_row("dailychallengeset", f"{USER}_{day:%Y%m%d}", {"user": USER, "localdate": day.isoformat(), "questionlist": json.dumps([{"questionid": QID}]),
                                                          "algorithmversion": "dc-v0", "inputs": "{}", "datecreated": iso(created)})
    seed_answer(QID, SEC, True, "dailychallenge", created + datetime.timedelta(hours=1))


def state():
    return must("state.json", call(me, "GET", LEARN + "state.json"))


def person():
    return must("person.json", call(admin, "GET", AN + "person.json?user=" + quote(USER)))


def required_topic(p):
    return next((t for t in p["risk"]["requiredtopics"] if t["id"] == T), None)


def upkeep(op):
    return call(op, "GET", AN + "upkeep.json")


def refused(res):
    """eMe's xconf permission refusal: anything but an ok JSON answer (403, or a redirect to the login page)."""
    return not (res[0] == 200 and isinstance(res[1], dict) and res[1].get("ok"))


try:
    ensure_user(USER, PASSWORD, "Forget", "users")
    ensure_user(MGR, MGR_PASSWORD, "Forgetmgr", "manager")
    wipe_user_rows()
    for sid in SETTINGS:
        setting(sid, None)
    setting("testu_timezone", "UTC")
    setting("testu_restdays", "0")  # no org rest days: every day counts
    setting("testu_streak_since", (TODAY - datetime.timedelta(days=90)).isoformat())
    me = login(USER, PASSWORD)
    mgr = login(MGR, MGR_PASSWORD)
    st0 = state()
    if not st0["topics"]:
        raise SystemExit("the learner sees no topics: nothing to seed")
    T = st0["topics"][0]["id"]
    LS = must("learn", call(me, "GET", LEARN + "next.json?" + urlencode({"mode": "learn", "topicid": T})))["items"]
    QID, SEC = LS[0]["questionid"], LS[0]["sectionid"]
    put_row("topicrequirement", REQ, {"jobrole": JOBROLE, "entitytopic": T, "requiredlevel": "competent"})
    usersave(USER, "jobrole", JOBROLE)
    print(f"org today {TODAY} (UTC), topic {T} required competent for {JOBROLE}")

    # ------------------------------------------------------------ state.json
    st = state()
    t0 = next(t for t in st["topics"] if t["id"] == T)
    ok("state.json topics carry percenttoday/bandtoday/freshness/forgettingk", all(k in t0 for k in ("percenttoday", "bandtoday", "freshness", "forgettingk")), t0)
    ok("state.json readinessvisible true with alerts unset (noshow)", st.get("readinessvisible") is True, st.get("readinessvisible"))

    # ------------------------------------------------------------ person.json shape, no return
    p = person()
    rt = required_topic(p)
    ok("person.json required topic carries upkeep/upkeepreason/freshness/percenttoday",
       rt is not None and all(k in rt for k in ("upkeep", "upkeepreason", "freshness", "percenttoday", "band", "masterypercent")), rt)
    ok("person.json risk.returnday null without a return", "returnday" in p["risk"] and p["risk"]["returnday"] is None, p["risk"].get("returnday"))

    # ------------------------------------------------------------ seeded return + wrong answer today below required -> action a
    seed_done(TODAY - datetime.timedelta(days=8))  # 7 missed days since: return = today
    seed_answer(QID, SEC, False, "learn", NOW)
    p = person()
    rt = required_topic(p)
    ok("person.json risk.returnday = today after 7 away days", p["risk"].get("returnday") == TODAY.isoformat(), p["risk"].get("returnday"))
    ok("person.json upkeep action/a: wrong since return, band below required", rt and rt["upkeep"] == "action" and rt["upkeepreason"] == "a", rt)

    # ------------------------------------------------------------ upkeep.json
    r = upkeep(admin)
    rows = r[1].get("rows", []) if r[0] == 200 and isinstance(r[1], dict) else []
    mine = [x for x in rows if x["user"] == USER and x["topicid"] == T]
    ok("upkeep.json admin: ok, settings {alerts, scope, graceday}", r[0] == 200 and r[1].get("ok") and set(r[1].get("settings", {})) == {"alerts", "scope", "graceday"}, r)
    ok("upkeep.json row: action/a with returnday today", mine and mine[0]["upkeep"] == "action" and mine[0]["upkeepreason"] == "a" and mine[0]["returnday"] == TODAY.isoformat(), mine)
    ok("upkeep.json rows: exactly the documented keys (no chat content)",
       all(set(x) == {"user", "name", "topicid", "topicname", "upkeep", "upkeepreason", "freshness", "returnday"} for x in rows), rows[:3])
    ok("upkeep.json rows: only review/action, action first",
       all(x["upkeep"] in ("review", "action") for x in rows) and [x["upkeep"] for x in rows] == sorted((x["upkeep"] for x in rows), key=lambda u: u != "action"), [x["upkeep"] for x in rows])
    ok("upkeep.json refuses a learner-role user", refused(upkeep(me)), upkeep(me))
    r = upkeep(mgr)
    ok("upkeep.json answers a manager", r[0] == 200 and isinstance(r[1], dict) and r[1].get("ok") is True, r)

    # ------------------------------------------------------------ alerts off
    setting("testu_readiness_alerts", "off")
    r = upkeep(admin)
    ok("alerts=off: no action rows", r[0] == 200 and not any(x["upkeep"] == "action" for x in r[1].get("rows", [])), r)
    ok("alerts=off: settings.alerts off", r[0] == 200 and r[1]["settings"]["alerts"] == "off", r)
    ok("alerts=off: state.json readinessvisible false", state().get("readinessvisible") is False)
    setting("testu_readiness_alerts", None)

    # ------------------------------------------------------------ invalid retention target
    setting("testu_retention_target", "abc")
    ok("invalid testu_retention_target: upkeep.json still 200", upkeep(admin)[0] == 200)
    ok("invalid testu_retention_target: state.json still 200", call(me, "GET", LEARN + "state.json")[0] == 200)
    ok("invalid testu_retention_target: person.json still 200", call(admin, "GET", AN + "person.json?user=" + quote(USER))[0] == 200)
    print("not covered live: rules b/c/d and catch-up finished (freshness depends on recall; pure ForgettingCheck covers them)")
finally:
    # every step on its own: one failure must not skip the restore of the rest
    def safe(fn, *a):
        try:
            fn(*a)
        except BaseException as e:
            print(f"cleanup step failed: {getattr(fn, '__name__', fn)}: {str(e)[:200]}")

    safe(wipe_user_rows)
    safe(delete_rows, "topicrequirement", [REQ])
    safe(restore_settings)
    safe(usersave, USER, "jobrole", "")
    for u in (USER, MGR):
        safe(lambda u=u: call(admin, "POST", "/services/testu/personas/disableuser.json", form={"userid": u}))
    safe(lambda: print(f"cleanup: {sum(len(es_ids(tb, {'term': {'user': USER}})) for tb in USER_TABLES)} test rows left, settings restored, test users disabled"))

print("PASS" if not FAILS else f"FAIL ({len(FAILS)}): " + "; ".join(FAILS))
sys.exit(1 if FAILS else 0)
PY
