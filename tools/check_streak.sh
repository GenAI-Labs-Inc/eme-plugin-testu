#!/bin/sh
. "$(dirname "$0")/es_detect.sh"
# Streak, session size, pauses, shifts, badges, catch-up, emails, area metric and the console policy endpoint (spec
# docs/superpowers/specs/2026-11-30-streak-and-session-size-design.md), against a local eMe as the test user streak.check@testu.local.
# LOCAL ONLY (refuses any other host). Pure checks: sh tools/wcheck.sh StreakCalcCheck BadgesCheck AreaMetricCheck LearningEngineCheck.
# Every row it writes (the user's tutoranswer, dailychallengeset, learningsession, streakpause, learnershift, streakprotector,
# learnerbadge, areaweek of its own jobrole streakcheck-area plus any areaweek row a recompute creates, the jobrole) is deleted at the end; streakpolicy
# rows are snapshotted, replaced for the run and put back. Every catalog setting it touches is put back as it was (a missing row is deleted
# again). The test user is left disabled with a fresh random password each run. auditevent rows of the policy changes stay (append-only).
# testu_timezone is set to a fixed-offset zone whose local hour is 9 right now, so the email `due` checks can see a non-null key.
# testu_restdays "0" means no rest days (a blank setting reads back as unset = the default 6,7).
# Admin: EME_USER (default admin.check@testu.local), signed in by code read from the local index.
# Usage: [EME_USER=<local admin email>] plugins/testu/tools/check_streak.sh   (EME_BASE / ES override the local URLs)
set -eu
exec python3 - "$@" <<'PY'
import datetime, json, math, os, secrets, sys, time, urllib.error, urllib.request
from zoneinfo import ZoneInfo
from http.cookiejar import CookieJar
from urllib.parse import quote, urlencode, urlparse

B = os.environ.get("EME_BASE", "http://localhost:8080/site/mediadb")
ES = os.environ.get("ES", "http://localhost:9200/site_catalog")
for u in (B, ES):
    if urlparse(u).hostname not in ("localhost", "127.0.0.1"):
        sys.exit(f"refusing non-local host: {u}")
os.environ.setdefault("EME_USER", "admin.check@testu.local")  # a local administrator signed in by code
USER, PASSWORD = "streak.check@testu.local", "Sc9-" + secrets.token_urlsafe(24)  # per run, never reused
ROLE, ROLE_NAME = "streakcheck-area", "Streakcheck Area"
FAILS = []
UTC = datetime.timezone.utc
LEARN = "/services/testu/learn/"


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


def login(user, password=None):
    """Code sign-in (upstream key sign-in has no passwords; password is ignored): request a code, read it from the local
    index, redeem it on login.json for a cookie session."""
    op = session()
    st, body = call(op, "POST", "/services/authentication/sendusercode.json", form={"email": user})
    if st != 200 or body.get("response", {}).get("status") != "ok":
        raise SystemExit(f"login {user}: sendusercode failed: {st} {body}")
    call(op, "POST", "/_refresh", base=ES.rsplit("/", 1)[0])  # the new code row is not searchable until the next refresh
    q = urlencode({"size": 1, "sort": "date:desc", "q": f'email:"{user}"'})
    st, hits = call(op, "GET", "/_all/templogincode/_search?" + q, base=ES.rsplit("/", 1)[0])
    code = hits["hits"]["hits"][0]["_source"]["securitycode"] if st == 200 and hits.get("hits", {}).get("hits") else None
    st, body = call(op, "POST", "/services/authentication/login.json", body={"id": user, "templogincode": code})
    if st != 200 or body.get("response", {}).get("status") != "ok":
        raise SystemExit(f"login {user} failed: {st} {body}")
    return op


admin = login(os.environ["EME_USER"], None)
es = session()
NOW = datetime.datetime.now(UTC)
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


def usersave(field, value):
    must(f"usersave {field}", call(admin, "POST", "/services/authentication/usersave.json", form={"username": USER, "field": field, field + "value": value}))


# ---------------------------------------------------------------- settings: snapshot, clear, restore
SETTINGS = ["testu_timezone", "testu_streak_since", "testu_restdays", "testu_pause_maxdays", "testu_pause_yeardays", "testu_areacompare",
            "testu_area_goal", "testu_badges_off", "testu_learn_size", "testu_seconds_learn", "testu_seconds_improve",
            "testu_seconds_dailychallenge", "testu_seconds_evaluation", "testu_protectors_max", "testu_protectors_every",
            "testu_catchup_mindays", "testu_dailychallenge_min", "testu_dailychallenge_max"]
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


# ---------------------------------------------------------------- org day
TZ = ["UTC"]


def tz9():
    """A fixed-offset zone whose local hour is 9 right now (the Daily Challenge email hour)."""
    h = datetime.datetime.now(UTC).hour
    off = (9 - h + 12) % 24 - 12
    return "UTC" if off == 0 else f"Etc/GMT{-off:+d}"


def set_tz():
    TZ[0] = tz9()
    setting("testu_timezone", TZ[0])


def today():
    return datetime.datetime.now(ZoneInfo(TZ[0])).date()


def ymd(d):
    return d.isoformat()


def monday(d):
    return d - datetime.timedelta(days=d.weekday())


# ---------------------------------------------------------------- the user's rows
USER_TABLES = ("tutoranswer", "tutorexposure", "dailychallengeset", "learningsession", "tutormastery", "tutordaily", "subtopicunlock",
               "streakpause", "learnershift", "streakprotector", "learnerbadge")


def wipe_user_rows(tables=USER_TABLES):
    for t in tables:
        delete_rows(t, es_ids(t, {"term": {"user": USER}}))
    delete_rows("learnertimezone", [USER])


def seed_answer(q, sec, correct, mode, at, conf="confident"):
    counter[0] += 1
    rid = f"scheck-a-{counter[0]}"
    put_row("tutoranswer", rid, {"user": USER, "entityquestion": q, "iscorrect": "true" if correct else "false", "answerconfidence": conf,
                                 "mode": mode, "hintlevel": "0", "datecreated": iso(at), "componentsection": sec})


def seed_done(day, correct=True):
    """A finished Daily Challenge on org day `day`: a one-question set plus the answer made after the set was created."""
    created = min(datetime.datetime.combine(day, datetime.time(6), UTC), NOW - datetime.timedelta(hours=2))
    put_row("dailychallengeset", f"{USER}_{day:%Y%m%d}", {"user": USER, "localdate": ymd(day), "questionlist": json.dumps([{"questionid": QID}]),
                                                           "algorithmversion": "dc-v0", "inputs": "{}", "datecreated": iso(created)})
    seed_answer(QID, SEC, correct, "dailychallenge", created + datetime.timedelta(hours=1))


def seed_pause(start, end):
    counter[0] += 1
    rid = f"scheck-p-{counter[0]}"
    put_row("streakpause", rid, {"user": USER, "startday": ymd(start), "endday": ymd(end), "pausereason": "vacation", "datecreated": iso(NOW)})
    return rid


def seed_history(days_ago=10):
    """Wrong answers on up to 6 learn questions, so a Daily Challenge has reinforcement to draw from."""
    for q in QIDS[:6]:
        seed_answer(q, SEC_OF[q], False, "learn", NOW - datetime.timedelta(days=days_ago))


# ---------------------------------------------------------------- endpoints as the learner
def state():
    return must("state.json", call(me, "GET", LEARN + "state.json"))


def nxt(**params):
    return call(me, "GET", LEARN + "next.json?" + urlencode(params))


def pause_post(**form):
    return call(me, "POST", LEARN + "pause.json", form=form)


def streak_month(month):
    return call(me, "GET", LEARN + "streak.json?month=" + month)


def day_state(d):
    return must("streak.json", streak_month(f"{d:%Y-%m}"))["days"][d.day - 1]["state"]


def week_state(st, d, key=None):
    """New vocabulary from streakinfo.week; key="streakweek" reads the legacy array old apps get."""
    rows = st["streakweek"] if key == "streakweek" else st["streakinfo"]["week"]
    return next(w["state"] for w in rows if w["date"] == ymd(d))


def badge(st, bid):
    return next((b for b in st["badges"] if b["id"] == bid), None)


def today_set_inputs():
    row = es_doc("dailychallengeset", f"{USER}_{today():%Y%m%d}")
    return json.loads(row["inputs"]) if row else {}


def reset():
    wipe_user_rows()
    refresh()


PP = LEARN + "streakpolicy.json"
AREA_BEFORE = set(es_ids("areaweek", {"match_all": {}}))
POLICY0 = {i: es_doc("streakpolicy", i) for i in es_ids("streakpolicy", {"match_all": {}})}

# ---------------------------------------------------------------- setup
try:
    users = must("users.json", call(admin, "GET", "/services/testu/personas/users.json"))["users"]
    existing = next((u for u in users if u["id"] == USER), None)
    if existing is None:
        must("createuser", call(admin, "POST", "/services/testu/personas/createuser.json", form={"email": USER, "firstName": "Streak", "lastName": "Check", "role": "users"}))
    elif not existing["enabled"]:
        usersave("enabled", "true")
    usersave("password", PASSWORD)
    put_row("jobrole", ROLE, {"name": ROLE_NAME})
    must("assign profile", call(admin, "POST", "/services/testu/personas/setprofiles.json", form={"user": USER, "primary": ROLE, "extras": "[]"}))
    wipe_user_rows()
    delete_rows("streakpolicy", list(POLICY0))
    for sid in SETTINGS:
        setting(sid, None)
    set_tz()
    me = login(USER, PASSWORD)
    st0 = state()
    if not st0["topics"]:
        raise SystemExit("the learner sees no topics: nothing to seed a Daily Challenge from")
    T = st0["topics"][0]["id"]
    LS = must("learn", nxt(mode="learn", topicid=T))["items"]
    QID, SEC = LS[0]["questionid"], LS[0]["sectionid"]
    QIDS = [i["questionid"] for i in LS]
    SEC_OF = {i["questionid"]: i["sectionid"] for i in LS}
    print(f"org zone {TZ[0]}, org today {today()}, topic {T}, {len(QIDS)} learn questions in the first session")

    # ------------------------------------------------------------ Task 1: session size + seconds, defaults
    print("== session size")
    reset()
    st = state()
    ok("state.json secondsperquestion defaults", st["secondsperquestion"] == {"learn": 90, "improve": 60, "dailychallenge": 60, "evaluation": 50}, st["secondsperquestion"])
    ok("state.json learnsize 6 with testu_learn_size unset", st["learnsize"] == 6, st["learnsize"])
    r = nxt(mode="learn", topicid=T)
    ok("next.json learn without size: at most 6 items", r[0] == 200 and len(r[1]["items"]) <= 6, r)
    r = nxt(mode="learn", topicid=T, size=3)
    ok("next.json learn size=3: at most 3 items (explicit size wins)", r[0] == 200 and len(r[1]["items"]) <= 3, r)

    # ------------------------------------------------------------ Task 4: streak, pauses, shifts
    print("== streak, pauses, shifts")
    reset()
    setting("testu_restdays", "0")  # no org rest days: every day is a plain day
    setting("testu_streak_since", ymd(today() - datetime.timedelta(days=90)))
    setting("testu_pause_yeardays", "0")  # no yearly limit for now
    t0 = today()
    st = state()
    ok("state.json streak fields", isinstance(st["streak"], int) and len(st["streakweek"]) == 7
       and all({"date", "state", "answered", "total"} <= set(w) for w in st["streakweek"])
       and "best" in st["streakinfo"] and "protectorsmax" in st["streakinfo"] and all(k in st["streakinfo"] for k in ("pause", "shift", "catchup"))
       and len(st["streakinfo"]["week"]) == 7 and isinstance(st.get("improvesize"), int), st)
    r = pause_post(action="create", **{"from": ymd(t0), "to": ymd(t0 + datetime.timedelta(days=14))})
    ok("pause create 15 days: 409 too_long (max 14)", r[0] == 409 and r[1].get("error") == "too_long", r)
    r = pause_post(action="create", **{"from": ymd(t0), "to": ymd(t0 + datetime.timedelta(days=2)), "reason": "vacation"})
    p1 = (r[1].get("pause") or {}).get("id") if isinstance(r[1], dict) else None
    ok("pause create today..today+2: 200 with an id", r[0] == 200 and p1, r)
    st = state()
    ok("state.json pausedtoday and today paused", st["streakinfo"]["pausedtoday"] is True and week_state(st, t0) == "paused", (st["streakinfo"], st["streakweek"]))
    ok("state.json legacy streakweek shows the paused day as rest (old apps)", week_state(st, t0, "streakweek") == "rest", st["streakweek"])
    ok("streak.json today paused", day_state(t0) == "paused")
    r = pause_post(action="create", **{"from": ymd(t0 + datetime.timedelta(days=1)), "to": ymd(t0 + datetime.timedelta(days=3))})
    ok("pause overlapping the first: 409 overlap", r[0] == 409 and r[1].get("error") == "overlap", r)
    r = pause_post(action="cancel", id=p1)
    ok("cancel a running pause: 409 already_started", r[0] == 409 and r[1].get("error") == "already_started", r)
    r = pause_post(action="end", id=p1)
    ok("end a pause that started today: pause null, row deleted, today pending/partial",
       r[0] == 200 and r[1].get("pause") is None and es_doc("streakpause", p1) is None and day_state(t0) in ("pending", "partial"), r)
    py = seed_pause(t0 - datetime.timedelta(days=1), t0 + datetime.timedelta(days=3))
    ok("seeded pause that started yesterday is paused today", day_state(t0) == "paused")
    r = pause_post(action="end", id=py)
    ok("end a pause that started yesterday: ends yesterday, yesterday paused, today pending",
       r[0] == 200 and (r[1].get("pause") or {}).get("to") == ymd(t0 - datetime.timedelta(days=1))
       and day_state(t0 - datetime.timedelta(days=1)) == "paused" and day_state(t0) in ("pending", "partial"), r)
    r = pause_post(action="create", **{"from": ymd(t0 + datetime.timedelta(days=5)), "to": ymd(t0 + datetime.timedelta(days=6))})
    pu = (r[1].get("pause") or {}).get("id") if isinstance(r[1], dict) else None
    ok("create an upcoming pause", r[0] == 200 and pu, r)
    r = pause_post(action="cancel", id=pu)
    ok("cancel an upcoming pause: 200 and the row is gone", r[0] == 200 and es_doc("streakpause", pu) is None, r)
    r = call(me, "GET", LEARN + "pause.json")
    ok("GET pause.json: 405 post_required", r[0] == 405 and r[1].get("error") == "post_required", r)
    r = pause_post(action="bogus")
    ok("pause.json unknown action: 400 bad_action", r[0] == 400 and r[1].get("error") == "bad_action", r)
    # streak.json month, limits, pauseleft
    reset()
    month = f"{t0:%Y-%m}"
    r = must("streak.json", streak_month(month))
    ndays = (datetime.date(t0.year + (t0.month == 12), t0.month % 12 + 1, 1) - datetime.date(t0.year, t0.month, 1)).days
    ok("streak.json month: all days, limits.maxdays 14, pauseleft null without a yearly limit",
       len(r["days"]) == ndays and r["limits"]["maxdays"] == 14 and r["pauseleft"] is None, r)
    setting("testu_pause_yeardays", "30")
    # within this year: late December's t0+10 is next year and would count 0 used days
    off = 10 if (t0 + datetime.timedelta(days=12)).year == t0.year else -12
    seed_pause(t0 + datetime.timedelta(days=off), t0 + datetime.timedelta(days=off + 2))
    r = must("streak.json", streak_month(month))
    used = 0
    for p in r["pauses"]:
        a, b = datetime.date.fromisoformat(p["from"]), datetime.date.fromisoformat(p["to"])
        a, b = max(a, datetime.date(t0.year, 1, 1)), min(b, datetime.date(t0.year, 12, 31))
        used += max(0, (b - a).days + 1)
    ok("streak.json pauseleft = 30 - paused days this year", r["limits"]["yeardays"] == 30 and r["pauseleft"] == max(0, 30 - used) and used >= 1, (r["pauseleft"], used))
    ok("streak.json month=bad: 400 bad_month", streak_month("bad")[0] == 400 and streak_month("bad")[1].get("error") == "bad_month")
    setting("testu_pause_yeardays", "0")
    reset()
    # shifts
    anchor = t0 + datetime.timedelta(days=3)
    r = call(me, "POST", LEARN + "shift.json", form={"pattern": "7x7", "anchor": ymd(anchor)})
    ok("shift POST 7x7: {pattern, anchor}", r[0] == 200 and r[1] == {"pattern": "7x7", "anchor": ymd(anchor)}, r)
    r = call(me, "GET", LEARN + "shift.json")
    ok("shift GET returns the same", r[0] == 200 and r[1] == {"pattern": "7x7", "anchor": ymd(anchor)}, r)
    ok("state.json streakinfo.shift.pattern 7x7", (state()["streakinfo"]["shift"] or {}).get("pattern") == "7x7")
    r = call(me, "POST", LEARN + "shift.json", form={"pattern": "9x9", "anchor": ymd(anchor)})
    ok("shift pattern 9x9: 400 bad_pattern", r[0] == 400 and r[1].get("error") == "bad_pattern", r)
    r = call(me, "POST", LEARN + "shift.json", form={"pattern": "7x7", "anchor": ymd(t0 - datetime.timedelta(days=61))})
    ok("shift anchor today-61: 400 bad_anchor", r[0] == 400 and r[1].get("error") == "bad_anchor", r)
    r = call(me, "POST", LEARN + "shift.json", form={"pattern": "none"})
    ok("shift none: {}", r[0] == 200 and r[1] == {}, r)
    # streak_since is written once, as a day
    setting("testu_streak_since", None)
    state()
    since = (es_doc("catalogsettings", "testu_streak_since") or {}).get("value", "")
    ok("testu_streak_since saved as a yyyy-MM-dd day after a read", len(since) == 10 and since == ymd(t0), since)
    setting("testu_streak_since", ymd(t0 - datetime.timedelta(days=90)))

    # ------------------------------------------------------------ Task 5: badges
    print("== badges")
    reset()
    seed_done(t0)
    st = state()
    b = badge(st, "first")
    ok("badge first earned after a finished Daily Challenge, not backfilled (celebrated false)", b and b["earned"] and b["celebrated"] is False, b)
    state()
    ids = es_ids("learnerbadge", {"bool": {"must": [{"term": {"user": USER}}, {"term": {"badgeid": "first"}}]}})
    ok("two reads leave exactly one learnerbadge row <user>_first", ids == [f"{USER}_first"], ids)
    ok("live badge row evidence is {}", (es_doc("learnerbadge", f"{USER}_first") or {}).get("evidence") == "{}", es_doc("learnerbadge", f"{USER}_first"))
    r = call(me, "POST", LEARN + "badgeseen.json", form={"id": "first"})
    ok("badgeseen first: {ok, id}", r[0] == 200 and r[1] == {"ok": True, "id": "first"}, r)
    ok("state.json first.celebrated true afterwards", badge(state(), "first")["celebrated"] is True)
    r = call(me, "POST", LEARN + "badgeseen.json", form={"id": "nonexistent"})
    ok("badgeseen unknown id: 404 unknown_badge", r[0] == 404 and r[1].get("error") == "unknown_badge", r)
    r = call(me, "POST", LEARN + "badgeseen.json", form={"id": "streak100"})
    ok("badgeseen a badge never earned: 404 unknown_badge", r[0] == 404 and r[1].get("error") == "unknown_badge", r)
    r = call(me, "GET", LEARN + "badgeseen.json")
    ok("badgeseen GET: 405", r[0] == 405, r)
    setting("testu_badges_off", "first")
    st = state()
    ok("testu_badges_off=first: no first in badges, the stored row stays",
       badge(st, "first") is None and es_doc("learnerbadge", f"{USER}_first") is not None, st["badges"])
    setting("testu_badges_off", None)
    # backfill: a learner whose 5 workday run predates testu_streak_since
    reset()
    setting("testu_streak_since", ymd(t0))
    run, d = [], t0 - datetime.timedelta(days=1)
    while len(run) < 5:
        if d.weekday() < 5:
            run.append(d)
        d -= datetime.timedelta(days=1)
    for d in run:
        seed_done(d)
    st = state()
    b5 = badge(st, "streak5")
    row = es_doc("learnerbadge", f"{USER}_streak5") or {}
    ok("backfill: streak5 earned and celebrated, row evidence backfill", b5 and b5["earned"] and b5["celebrated"] and "backfill" in str(row.get("evidence")), (b5, row))
    ok("backfill: first earned and celebrated", badge(st, "first")["celebrated"] is True, badge(st, "first"))
    setting("testu_streak_since", ymd(t0 - datetime.timedelta(days=90)))

    # ------------------------------------------------------------ Task 6: catch-up
    print("== catch-up")
    reset()
    seed_history()
    seed_done(t0 - datetime.timedelta(days=8))
    st = state()
    cu = st["streakinfo"]["catchup"]
    ok("state.json streakinfo.catchup.daysaway >= 5 after 7+ missed days", cu is not None and cu["daysaway"] >= 5, st["streakinfo"])
    r = nxt(mode="dailychallenge")
    inp = today_set_inputs()
    items = r[1]["items"] if r[0] == 200 else []
    ok("catch-up set has no new items", r[0] == 200 and items and not any(i.get("bucket") == "new" for i in items), r)
    ok("catch-up inputs.catchup.daysaway equals state.json's", cu and (inp.get("catchup") or {}).get("daysaway") == cu["daysaway"], (inp.get("catchup"), cu))
    ok("catch-up size <= min(15, 1 + ceil(days/2))", cu and len(items) <= min(15, 1 + math.ceil(cu["daysaway"] / 2)), (len(items), cu))
    r2 = nxt(mode="dailychallenge")
    ok("second call the same day returns the same set", r2[0] == 200 and [i["questionid"] for i in r2[1]["items"]] == [i["questionid"] for i in items], r2)
    reset()
    seed_history()
    seed_done(t0 - datetime.timedelta(days=2))
    st = state()
    r = nxt(mode="dailychallenge")
    ok("daysAway below testu_catchup_mindays: no catchup in state or in the stored inputs",
       st["streakinfo"]["catchup"] is None and r[0] == 200 and "catchup" not in today_set_inputs(), (st["streakinfo"], today_set_inputs()))

    # ------------------------------------------------------------ Task 7: emails and day copy
    print("== emails")
    set_tz()  # the local hour must be 9 for a non-null `due`
    t0 = today()
    key = f"{USER}_{t0:%Y%m%d}"
    reset()
    setting("testu_restdays", "0")
    setting("testu_streak_since", ymd(t0 - datetime.timedelta(days=90)))
    r = call(me, "GET", LEARN + "dailychallengeemail.json")
    if r[0] == 409:
        print("skip: dailychallengeemail due checks (learnurl_not_configured)")
    else:
        ok("email due: a plain day at the email hour gives the day key", r[0] == 200 and r[1].get("due") == key, (r[0], r[1].get("due") if isinstance(r[1], dict) else r[1], key))
        pid = seed_pause(t0, t0 + datetime.timedelta(days=1))
        r = call(me, "GET", LEARN + "dailychallengeemail.json")
        ok("email due: null on a pause day", r[0] == 200 and r[1].get("due") is None, r[1])
        delete_rows("streakpause", [pid])
        call(me, "POST", LEARN + "shift.json", form={"pattern": "7x7", "anchor": ymd(t0)})  # today = first day off
        r = call(me, "GET", LEARN + "dailychallengeemail.json")
        ok("email due: null on a shift rest day", r[0] == 200 and r[1].get("due") is None, r[1])
        call(me, "POST", LEARN + "shift.json", form={"pattern": "none"})
        setting("testu_restdays", str(t0.isoweekday()))
        r = call(me, "GET", LEARN + "dailychallengeemail.json")
        ok("email due: null on an org rest day (testu_restdays has today)", r[0] == 200 and r[1].get("due") is None, r[1])
        setting("testu_restdays", "0")
        r = call(me, "GET", LEARN + "dailychallengeemail.json")
        ok("email due: back to the day key once nothing skips today", r[0] == 200 and r[1].get("due") == key, r[1])
    # day copy after a Saturday: Sunday-only rest, the days in between paused
    reset()
    setting("testu_restdays", "7")
    sat = t0 - datetime.timedelta(days=(t0.weekday() - 5) % 7 or 7)  # the latest Saturday before today
    seed_done(sat)
    if sat + datetime.timedelta(days=1) <= t0 - datetime.timedelta(days=1):
        seed_pause(sat + datetime.timedelta(days=1), t0 - datetime.timedelta(days=1))
    r = nxt(mode="dailychallenge")
    recent = ((r[1].get("daycopy") or {}).get("recent") or "") if r[0] == 200 else ""
    low = recent.lower()
    if (t0 - sat).days == 1:
        ok("daycopy.recent the day after a Saturday says yesterday", "ayer" in low or "yesterday" in low, recent)
    else:
        ok("daycopy.recent names Saturday, not Friday", ("sábado" in low or "saturday" in low) and "viernes" not in low and "friday" not in low, recent)
    # weekly summary counts today
    reset()
    setting("testu_restdays", "0")
    for i in range(3):
        seed_done(t0 - datetime.timedelta(days=i))
    r = call(me, "GET", LEARN + "weeklysummaryemail.json?as=learner")
    if r[0] == 409:
        print("skip: weeklysummaryemail streak line (learnurl_not_configured)")
    else:
        html = r[1].get("html", "") if isinstance(r[1], dict) else ""
        ok("weekly summary: a 3-day streak done today reads 3", r[0] == 200 and ("3 Daily Challenges in a row" in html or "3 Desafíos Diarios seguidos" in html), (r[0], html[:200]))

    # ------------------------------------------------------------ Task 8: area metric
    print("== area metric")
    reset()
    delete_rows("areaweek", es_ids("areaweek", {"term": {"area": ROLE}}))
    t0 = today()
    mon = monday(t0)
    prev = mon - datetime.timedelta(days=7)
    setting("testu_restdays", "0")
    setting("testu_streak_since", ymd(t0 - datetime.timedelta(days=90)))
    setting("testu_areacompare", "true")
    setting("testu_area_goal", "80")
    seed_done(t0)
    seed_answer(QID, SEC, True, "learn", datetime.datetime.now(UTC) - datetime.timedelta(minutes=5))
    must("recompute", call(admin, "GET", "/services/testu/analytics/recompute.json"))
    wid, row = f"{ROLE}_{mon}", None
    for _ in range(60):
        row = es_doc("areaweek", wid)
        if row:
            break
        time.sleep(3)
    ok("recompute wrote this week's areaweek row for the area", row is not None, (wid, es_ids("areaweek", {"match_all": {}})))
    if row:
        active, met, pct = int(row["activelearners"]), int(row["metlearners"]), int(row["percent"])
        ok("areaweek counts: active 1 (the area's only learner), met <= active, percent = round(100 met / active)",
           active == 1 and met <= active and pct == int(100 * met / active + 0.5), row)
        ok("areaweek row has no user or email", USER not in json.dumps(row) and "streak.check" not in json.dumps(row), row)
    ok("state.json area null with fewer than 5 other active learners", state()["area"] is None, state()["area"])

    def area_row(week, active, met, pct):
        put_row("areaweek", f"{ROLE}_{week}", {"area": ROLE, "arealabel": ROLE_NAME, "weekstart": ymd(week), "activelearners": str(active),
                                              "metlearners": str(met), "percent": str(pct)})

    area_row(mon, 6, 5, 83)
    ok("state.json area {label, percent, goal 80, met true} with 6 active", state()["area"] == {"label": ROLE_NAME, "percent": 83, "goal": 80, "met": True}, state()["area"])
    area_row(mon, 6, 4, 67)
    ok("state.json area met false under the goal", (state()["area"] or {}).get("met") is False, state()["area"])
    area_row(mon, 5, 4, 80)
    ok("state.json area null with 4 other active learners", state()["area"] is None, state()["area"])
    area_row(mon, 6, 5, 83)
    setting("testu_areacompare", "false")
    st = state()
    ok("testu_areacompare false: area null and no earned area badge", st["area"] is None and not (badge(st, "area") or {}).get("earned"), (st["area"], badge(st, "area")))
    setting("testu_areacompare", "true")
    # the area badge: previous week row visible, learner met every day of that week
    delete_rows("learnerbadge", es_ids("learnerbadge", {"term": {"user": USER}}))
    for i in range(7):
        seed_done(prev + datetime.timedelta(days=i))
    area_row(prev, 6, 5, 85)
    st = state()
    ok("area badge earned: previous week 85 % with 6 active and every day done",
       (badge(st, "area") or {}).get("earned") is True and es_doc("learnerbadge", f"{USER}_area") is not None, (badge(st, "area"), st["badges"]))
    delete_rows("learnerbadge", [f"{USER}_area"])
    area_row(prev, 6, 4, 70)
    ok("area badge not earned at 70 %", not (badge(state(), "area") or {}).get("earned"), badge(state(), "area"))
    area_row(prev, 6, 5, 85)
    delete_rows("learnerbadge", [f"{USER}_area"])
    delete_rows("dailychallengeset", [f"{USER}_{prev + datetime.timedelta(days=2):%Y%m%d}"])
    ok("area badge not earned with a missed day", not (badge(state(), "area") or {}).get("earned"), badge(state(), "area"))
    setting("testu_areacompare", None)
    setting("testu_area_goal", None)

    # ------------------------------------------------------------ Task 9: console policy endpoint
    print("== streak policy endpoint")
    reset()
    setting("testu_restdays", None)  # unset = the default 6,7
    setting("testu_pause_yeardays", None)  # unset = the default 30 (Task 4 left it at "0")
    r = call(admin, "GET", PP)
    g = r[1] if r[0] == 200 else {}
    ok("policy GET as admin: defaults", r[0] == 200 and g.get("restdays") == "6,7" and g.get("pausemaxdays") == 14 and g.get("pauseyeardays") == 30
       and g.get("areacompare") is False and g.get("areagoal") == 80 and g.get("overrides") == [] and g.get("canmanage") is True, r)
    for form, err in (({"pausemaxdays": "0"}, "bad_pausemaxdays"), ({"pausemaxdays": "61"}, "bad_pausemaxdays"), ({"pauseyeardays": "366"}, "bad_pauseyeardays"),
                      ({"areagoal": "101"}, "bad_areagoal"), ({"restdays": "8"}, "bad_restdays"), ({"restdays": "6,x"}, "bad_restdays"),
                      ({"areacompare": "maybe"}, "bad_areacompare"), ({"overrides": "not json"}, "bad_overrides"),
                      ({"overrides": json.dumps([{"jobrole": "no-such-role", "pausemaxdays": 5, "pauseyeardays": 5}])}, "bad_overrides"),
                      ({"overrides": json.dumps([{"jobrole": ROLE, "pausemaxdays": 99, "pauseyeardays": 5}])}, "bad_pausemaxdays")):
        r = call(admin, "POST", PP, form=form)
        ok(f"policy POST {form}: 400 {err}", r[0] == 400 and r[1].get("error") == err, r)
    ok("policy rejects saved nothing", call(admin, "GET", PP)[1].get("pausemaxdays") == 14 and not es_ids("streakpolicy", {"match_all": {}}))
    r = call(admin, "POST", PP, form={"restdays": "7", "pausemaxdays": "20", "pauseyeardays": "40", "areacompare": "true", "areagoal": "70"})
    ok("policy POST then GET round-trip", r[0] == 200 and r[1].get("restdays") == "7" and r[1].get("pausemaxdays") == 20 and r[1].get("pauseyeardays") == 40
       and r[1].get("areacompare") is True and r[1].get("areagoal") == 70, r)
    ok("policy GET returns what was saved", call(admin, "GET", PP)[1].get("pausemaxdays") == 20)
    r = must("streak.json", streak_month(f"{today():%Y-%m}"))
    ok("the pause code reads the saved org limits (streak.json limits 20 / 40)", r["limits"] == {"maxdays": 20, "yeardays": 40}, r["limits"])
    t0 = today()
    r = pause_post(action="create", **{"from": ymd(t0), "to": ymd(t0 + datetime.timedelta(days=20))})
    ok("pause of 21 days: 409 too_long under max 20", r[0] == 409 and r[1].get("error") == "too_long", r)
    r = pause_post(action="create", **{"from": ymd(t0), "to": ymd(t0 + datetime.timedelta(days=19))})
    ok("pause of 20 days: 200 under max 20", r[0] == 200, r)
    delete_rows("streakpause", es_ids("streakpause", {"term": {"user": USER}}))
    ov = [{"jobrole": ROLE, "pausemaxdays": 30, "pauseyeardays": 60}]
    r = call(admin, "POST", PP, form={"overrides": json.dumps(ov)})
    ok("override for a job profile: GET returns it with its name",
       r[0] == 200 and r[1].get("overrides") == [{"jobrole": ROLE, "name": ROLE_NAME, "pausemaxdays": 30, "pauseyeardays": 60}], r)
    r = must("streak.json", streak_month(f"{today():%Y-%m}"))
    ok("the learner of that profile gets the override's higher limits (30 / 60)", r["limits"] == {"maxdays": 30, "yeardays": 60}, r["limits"])
    r = call(admin, "POST", PP, form={"overrides": json.dumps([{"jobrole": ROLE}])})
    ok("an override without both values deletes its row", r[0] == 200 and r[1].get("overrides") == [] and es_doc("streakpolicy", ROLE) is None, r)
    r = call(admin, "POST", PP, form={"restdays": ""})
    ok("restdays empty: GET reads back empty (no rest days)", r[0] == 200 and r[1].get("restdays") == "", r)
    r = call(admin, "POST", PP, form={"restdays": "7,6"})
    ok("restdays 7,6 saved sorted as 6,7", r[0] == 200 and r[1].get("restdays") == "6,7", r)
    r = call(me, "GET", PP)
    ok("policy GET as the learner: 403", r[0] == 403, r)
    r = call(me, "POST", PP, form={"pausemaxdays": "5"})
    ok("policy POST as the learner: 403 and nothing changed", r[0] == 403 and call(admin, "GET", PP)[1].get("pausemaxdays") == 20, r)
finally:
    # every step on its own: one failure must not skip the restore of the rest
    def safe(fn, *a):
        try:
            fn(*a)
        except BaseException as e:
            print(f"cleanup step failed: {getattr(fn, '__name__', fn)}: {str(e)[:200]}")

    safe(wipe_user_rows)
    safe(lambda: delete_rows("areaweek", es_ids("areaweek", {"term": {"area": ROLE}})))
    safe(lambda: delete_rows("areaweek", [i for i in es_ids("areaweek", {"match_all": {}}) if i not in AREA_BEFORE]))
    safe(lambda: delete_rows("streakpolicy", es_ids("streakpolicy", {"match_all": {}})))
    for i, src in POLICY0.items():
        safe(lambda i=i, src=src: put_row("streakpolicy", i, {k: v for k, v in src.items() if k != "id"}))
    safe(restore_settings)
    safe(usersave, "jobrole", "")
    safe(usersave, "primaryjobrole", "")
    safe(delete_rows, "jobrole", [ROLE])
    safe(lambda: call(admin, "POST", "/services/testu/personas/disableuser.json", form={"userid": USER}))
    safe(lambda: print(f"cleanup: {sum(len(es_ids(tb, {'term': {'user': USER}})) for tb in USER_TABLES) + len(es_ids('areaweek', {'term': {'area': ROLE}}))} test rows left, settings restored, test user disabled"))

print("PASS" if not FAILS else f"FAIL ({len(FAILS)}): " + "; ".join(FAILS))
sys.exit(1 if FAILS else 0)
PY
