# Streak, Session Size and Badges Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Cap sessions at their planned size with honest per-session estimates, and replace the workday streak with a fair calendar-day streak: org rest days, planned pauses, shift patterns and protectors. Add a catch-up review after time away, permanent badges and an opt-in cooperative area metric, all shown on a new Hoy streak card.

**Architecture:**
- **Server:**
  - Two new pure classes in `tech.genailabs.tutor`: `StreakCalc` (all streak arithmetic) and `Badges` (catalog plus earn rules), checked by `tools/*Check.java`.
  - `TestULearningModule` loads the rows, calls them, writes the audit and badge rows, and serves new endpoints.
  - `LearningEngine` gets the size settings and the catch-up mode of dc-v0.
  - A small `AreaMetric` runs in the 15-minute `computemastery` pass.
- **App:** the learner app reads the new `state.json` fields. Then:
  - Hoy gets the streak card, replacing `_StreakChip`.
  - New pause sheet, streak calendar and shift screens.
  - The badge collection replaces `_Stamps`.
  - The debrief ends with "¿Otra ronda?".
  - The console gets a "Racha" panel inside Progresión.

**Tech Stack:**
- Java 17 eMe modules (`org.json.simple`), with Elasticsearch searchers via `MediaArchive`.
- Field XML (catalog plugin plus the site mirror).
- Flutter 3: hand-formatted Dart, tested with `FakeEmeHttp`.
- Python live checks.

**Spec:** `/Users/DSANJORGE/Code/EMEGenAILabs/.worktrees/motivacion/eme-server-minsur/plugins/testu/docs/superpowers/specs/2026-11-30-streak-and-session-size-design.md`. Read it whole first. The sections "Calls made in review" and "Decided with Diego after review" are binding.
**UI reference:** the approved prototype `/Users/DSANJORGE/Code/EMEGenAILabs/docs/prototypes/testu-racha-prototipo.html` (https://claude.ai/artifact/CaZoz4MD1D7hVT5KSnFXQR). It sets the Spanish copy, layout and states. Where the prototype and the spec differ, the spec wins.

## Global Constraints

### Where the work happens
- **Server plugin worktree:** `/Users/DSANJORGE/Code/EMEGenAILabs/.worktrees/motivacion/eme-server-minsur/plugins/testu`, branch `feat/motivacion-ab`.
  - Java lives in `code/tech/genailabs/tutor/`, endpoints in `html/services/testu/learn/`, checks in `tools/`.
- **Site worktree (field XML mirror):** `/Users/DSANJORGE/Code/EMEGenAILabs/.worktrees/motivacion/eme-server-minsur`, branch `feat/motivacion-ab`.
  - Field XML goes in `webapp/WEB-INF/data/site/catalog/fields/`, lists in `webapp/WEB-INF/data/site/catalog/lists/`.
- **Catalog plugin:** `plugins/catalog` in the site worktree is the shared **main** checkout (`/Users/DSANJORGE/Code/EMEGenAILabs/eme-server-minsur/plugins/catalog`).
  - Add files to `html/data/fields/` there and commit on `main` by explicit path.
  - Never switch branches in it.
- **App worktree:** `/Users/DSANJORGE/Code/EMEGenAILabs/.worktrees/motivacion/app-genailabs`, branch `feat/motivacion-ab`.
  - Code in `lib/testu/` and `lib/admin/`, tests in `test/`.

### Working rules
- **Shared checkouts.** Peers share the catalog checkout and the local Tomcat.
  - Make exact-string edits only, and stage files by explicit path.
  - Never use `git add -A`, `git add .` or `git commit -a`.
  - Announce before any Tomcat restart.
- **Never push.** Deploys run from OpenCode on the servers; we stop at commit.
- **Commit trailer.** Every commit message ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- **Never run `dart format`** (the files are hand-formatted). Match the surrounding formatting.
- **No Groovy.** Never add Groovy for features (CLAUDE.md §1). The one allowed touch is a single Java call added to the existing event script `webapp/site/catalog/events/scripts/testu/computemastery.groovy` (Task 8).
- **No new console permission.** The "Racha" panel lives inside Progresión and reuses `canManageProgression`. A new `*_admin` permission would need grant rows on every server.

### Product copy rules
- Copy goes through `L('English', 'Español')`. Tests assert the English side (`flutter_test_config.dart` pins `en`). Spanish copy matches the prototype.
- **Never show question totals:** no "k/N", no "quedan N", no estimate built from a bank or remaining total. Counters show answered only.
  - Estimates are per session: `≈ round(n × s / 60) min`, where n = the questions of that session only.
  - The old `answered`/`total` fields of `streakweek` stay in JSON for old apps; the new UI never renders `total`.
- **Tooltips everywhere:** every new indicator (flame count, week dot, protector, area line, badge, calendar day) gets a one-sentence Spanish tooltip, the prototype's `TIP` texts.
- **Tutor name** comes from org config (`tutorName(archive)` on the server, persona in the app). Never hardcode "IRIS".
- **Area output is counts and percentages only.** Never names, never an individual's value, and hidden under `PEER_K` (5) other active learners.

### Data rules
- **Field id renames (ruling 2026-11-30, mapping clashes found in Task 2):** `streakprotector.day` → `protectday`; `areaweek.active` → `activelearners`, `areaweek.met` → `metlearners`; `streakpause.reason` → `pausereason`; `learnershift.pattern` → `shiftpattern`; `learnerbadge.badge` → `badgeid`. Stored field ids only; endpoint JSON keys are unchanged.
- Day values are `yyyy-MM-dd` strings: `LearningEngine.ymd` / `parseYmd`, keyword `not_analyzed`.
- Instants are `type="date"` written as `Date`.
- Integers that may stay blank use `datatype="long"`.
- A field id must be mapped the same way in every table (CLAUDE.md §6): copy `user` exactly from `dailychallengeset.xml`.
- Streak days, skips and emails use the org timezone (`LearningEngine.challengeDate`, `orgZone()`), never the learner's own.

### Settings and defaults
New catalog settings, read through `engine.setting(...)`; a blank or invalid value means the default:
- `testu_learn_size` 6 (1–30)
- `testu_improve_size` 10 (1–30)
- `testu_dailychallenge_min` / `_max` default 1 / 15
- `testu_seconds_learn` 90, `testu_seconds_improve` 60, `testu_seconds_dailychallenge` 60, `testu_seconds_evaluation` 50
- `testu_restdays` "6,7"
- `testu_pause_maxdays` 14
- `testu_pause_yeardays` 30 (0 = no yearly limit)
- `testu_protectors_max` 2
- `testu_protectors_every` 7
- `testu_catchup_mindays` 5
- `testu_badges_off` ""
- `testu_areacompare` false
- `testu_area_goal` 80
- `testu_streak_since` (yyyy-MM-dd; see Task 3)

### Test commands
- **Pure server checks:** `sh tools/wcheck.sh <CheckName ...>`, created in Task 1. It compiles this worktree's `code/` into a temp dir ahead of the main server's classpath and runs `tools/<CheckName>.java`. A compile error aborts with the javac output.
- **Live checks** (`tools/check_streak.sh`, Task 9) run against the local Tomcat, which serves the **main** checkouts. They are written in Tasks 4–8 and run in Task 14 after merge.
- **App tests:** `flutter test test/<file>_test.dart` from the app worktree.

## Review Focus

1. **Day at the edges.**
   - A Daily Challenge finished at 23:58 org time counts for that day.
   - "Today" never shows `missed`.
   - Tests: `StreakCalcCheck.todayNeverMissed` and `dayBoundaryOrgZone` (Task 3).
2. **Pause edits around today.**
   - Cancelling a future pause deletes it.
   - "Terminar pausa" on day 3 keeps days 1–2 paused and makes today a normal day.
   - A pause that started yesterday cannot be re-created over itself.
   - Tests: `PauseCheck.endEarlyKeepsPast` and `overlapRefused` (Task 4).
3. **Shift change mid-history.**
   - Days before the new `validfrom` keep the old pattern.
   - An anchor in the past or future both derive the same cycle.
   - Tests: `StreakCalcCheck.shiftHistoryKept` and `anchorEitherSide` (Task 3).
4. **Upgrading a live learner.**
   - Days before `testu_streak_since` use the old workday rule, so no current or best streak shrinks on deploy day.
   - Old apps still parse `streak`, `streakweek` and `badges`.
   - Tests: `StreakCalcCheck.legacyBeforeSince` (Task 3) and the `state.json` legacy keys (Task 4 live check).
5. **Badges never lost.**
   - A broken streak or `testu_badges_off` hides badges but never deletes `learnerbadge` rows.
   - A second read never duplicates or re-celebrates.
   - Tests: `BadgesCheck.idempotentEarn`, `offHidesNotDeletes` (Task 5) and the app test `celebratesOnce` (Task 12).

---

## File map

**Server** (plugin worktree):
- `code/tech/genailabs/tutor/StreakCalc.java` (new, pure): day kinds, streak walk, protectors, week and month states, next milestone, days away, pause validation, limit resolution.
- `code/tech/genailabs/tutor/Badges.java` (new, pure): catalog, earn evaluation, filtering by `testu_badges_off`.
- `code/tech/genailabs/tutor/AreaMetric.java` (new): the pure `weekPercent` plus `recomputeWeek(archive, now)`.
- `code/tech/genailabs/tutor/LearningEngine.java`:
  - `DC_DEFAULT_MIN/MAX` become 1/15; new `sizeSetting`;
  - `buildDailyChallenge` gains catch-up;
  - `secondsPerQuestion()`.
- `code/tech/genailabs/tutor/TestULearningModule.java`:
  - learn and improve size defaults;
  - `state.json` streak, badge and area fields;
  - new endpoints `streak.json`, `pause.json`, `shift.json`, `badgeseen.json`, `streakpolicy.json`;
  - email skip rules.
- `code/tech/genailabs/tutor/WeeklySummaryEmail.java`: streak line from `StreakCalc`.
- `html/services/testu/learn/{streak,pause,shift,badgeseen,streakpolicy}.{xconf,json}`; beans are already registered (`TestULearningModule`).
- `tools/wcheck.sh`, `tools/StreakCalcCheck.java`, `tools/BadgesCheck.java`, `tools/AreaMetricCheck.java`.
- Extended: `tools/LearningEngineCheck.java` and `tools/DailyChallengeEmailCheck.java`.
- `tools/check_streak.sh` (live).

**Field XML:** catalog main checkout `html/data/fields/`, mirrored to `webapp/WEB-INF/data/site/catalog/fields/`:
- `streakpause.xml`, `learnershift.xml`, `streakprotector.xml`, `learnerbadge.xml`, `areaweek.xml`, `streakpolicy.xml`.
- List `webapp/WEB-INF/data/site/catalog/lists/shiftpattern.xml`.

**App** (app worktree):
- `lib/testu/testu_learn.dart`:
  - `LearnMeta` gains `best`, `protectors`, `nextMilestone`, `pause`, `shift`, `catchupDays`, `area`, `secondsPerQuestion`, `learnSize` and `badges` as `List<Badge>`;
  - API functions for the new endpoints.
- `lib/testu/testu_streak.dart` (new): `StreakCard`, `StreakDot`, `PauseSheet`, `StreakCalendarScreen`, `ShiftScreen`.
- `lib/testu/testu_badges.dart` (new): `BadgeCollection`, badge catalog copy and icons.
- `lib/testu/testu_shell.dart`: Hoy layout (streak card replaces `_StreakChip`); Daily Challenge card variants; mission card hidden when `status == 'done'`; week dots removed from it.
- `lib/testu/testu_dashboard.dart`: `_StreakCard` and the "You and your team" block removed.
- `lib/testu/testu_profile.dart`: rows for shift, badges and pause; `_Stamps` replaced.
- `lib/testu/testu_session.dart`: `TestuDebriefScreen` gets the "Another round?" / "Done for today" footer; `resumeSavedSession` caps Learn.
- `lib/testu/testu_topics.dart`, `testu_actions.dart`: per-session estimates on start buttons.
- `lib/admin/admin_progression.dart` + `admin_api.dart`: "Racha" panel.
- Tests:
  - `test/testu_streak_test.dart`, `test/testu_badges_test.dart`, `test/admin_streak_policy_test.dart` (new);
  - extended: `test/testu_learn_test.dart`, `test/testu_mission_test.dart`, `test/testu_saved_session_test.dart`.

---

### Task 1: Session sizes, estimates and the check runner

**Files:**
- Create: `tools/wcheck.sh`
- Modify:
  - `code/tech/genailabs/tutor/LearningEngine.java:3175` (constants) and a new `sizeSetting`, `secondsPerQuestion`;
  - `TestULearningModule.java:257-283` (`next.json`), `:83` area of `state` (adds fields).
- Test: `tools/LearningEngineCheck.java`

**Interfaces:**
- Produces:
  - `public static int LearningEngine.sizeSetting(String inValue, int inDefault, int inLo, int inHi)`: a blank, unparsable or out-of-range value returns `inDefault`.
  - `public JSONObject LearningEngine.secondsPerQuestion()`: `{learn, improve, dailychallenge, evaluation}` as ints.
  - `state.json` adds `secondsperquestion` and `learnsize`.

- [ ] **Step 1: Create `tools/wcheck.sh`.**
  - `ROOT=/Users/DSANJORGE/Code/EMEGenAILabs/eme-server-minsur`.
  - `CP` is built exactly as in `tools/check_learning.sh:13`.
  - `OUT=$(mktemp -d)`; `javac -nowarn -d $OUT -cp "$CP" $(find "$(dirname "$0")/../code" -name '*.java')`.
  - Then, for each argument: `java -cp "$OUT:$CP" "$(dirname "$0")/$1.java"`.
  - `set -eu`; delete `$OUT` on exit.
- [ ] **Step 2: Baseline.** Run `sh tools/wcheck.sh LearningEngineCheck`. Expected: its current last line (all ok). Record any pre-existing FAIL in the commit message.
- [ ] **Step 3: Write the failing checks** in `LearningEngineCheck`:
  - `sizeSetting(null,6,1,30)==6`, `sizeSetting("12",6,1,30)==12`, `sizeSetting("0",6,1,30)==6`, `sizeSetting("31",6,1,30)==6`, `sizeSetting("x",10,1,30)==10`;
  - `dcSizes(null,null)` returns `{1,15,null}`;
  - `dcSizes("1","1")` returns `{1,1,null}`.
- [ ] **Step 4: Run.** `sh tools/wcheck.sh LearningEngineCheck` → FAIL (`sizeSetting` undefined).
- [ ] **Step 5: Implement.**
  - `DC_DEFAULT_MIN = 1, DC_DEFAULT_MAX = 15`.
  - `sizeSetting`, and `secondsPerQuestion()` reading `testu_seconds_*` with defaults 90/60/60/50 (valid 10–600).
  - In `next.json`, learn without `size` caps at `sizeSetting(setting("testu_learn_size"),6,1,30)`, the same trim loop as `size`; an explicit `size` still wins.
  - Improve's default becomes `sizeSetting(setting("testu_improve_size"),10,1,30)`.
  - `state.json` puts `secondsperquestion` and `learnsize`.
- [ ] **Step 6: Run.** `sh tools/wcheck.sh LearningEngineCheck` → all ok.
- [ ] **Step 7: Live assertions** (written in Task 9, run in Task 14): `next.json?mode=learn` without `size` returns ≤ 6 items; `state.json.secondsperquestion.learn == 90`.
- [ ] **Step 8: Commit** `tools/wcheck.sh`, `LearningEngine.java`, `TestULearningModule.java`, `tools/LearningEngineCheck.java`: "TestU: session size settings, DC 1–15, per-mode seconds".

### Task 2: Tables

**Files:**
- Create in the catalog `html/data/fields/` and the site mirror: `streakpause.xml`, `learnershift.xml`, `streakprotector.xml`, `learnerbadge.xml`, `areaweek.xml`, `streakpolicy.xml`.
- Create: site `lists/shiftpattern.xml`.

**Interfaces:**
- Produces (field ids; table = searcher name):
  - `streakpause`: `user`, `startday`, `endday`, `reason` (vacation|other), `datecreated` (date).
  - `learnershift`: id `<user>_<validfrom>`; `user`, `pattern` (list shiftpattern), `anchorday`, `validfrom`.
  - `streakprotector`: id `<user>_<day>_<kind>`; `user`, `day`, `kind` (earn|use).
  - `learnerbadge`: id `<user>_<badge>`; `user`, `badge`, `earnedat` (date), `evidence` (text, not indexed), `celebrated` (boolean).
  - `areaweek`: id `<area>_<weekstart>`; `area`, `arealabel`, `weekstart`, `active`, `met`, `percent` (all long).
  - `streakpolicy`: id = jobrole id or `org`; `pausemaxdays`, `pauseyeardays` (long).

- [ ] **Step 1: Check the field ids against existing mappings.** Run `cd /Users/DSANJORGE/Code/EMEGenAILabs/eme-server-minsur && grep -rl 'property id="\(startday\|endday\|reason\|pattern\|anchorday\|validfrom\|day\|kind\|badge\|earnedat\|evidence\|celebrated\|area\|arealabel\|weekstart\|active\|met\|percent\|pausemaxdays\|pauseyeardays\)"' plugins/*/html/data/fields webapp/WEB-INF/data/*/catalog/fields webapp/WEB-INF/data/system/fields`. For every hit, copy that declaration exactly (type, `indextype`, `keyword`). Only an id with no hit gets a new declaration.
- [ ] **Step 2: Write the six field XMLs** with `user` copied from `dailychallengeset.xml`, and the list `shiftpattern` (7x7, 14x14, 4x3, 5x2; name = id).
- [ ] **Step 3: Verify.** `xmllint --noout` on each file → no output; `diff` catalog vs mirror for each → identical.
- [ ] **Step 4: Commit.**
  - Catalog, on main, by explicit paths: "TestU tables: streak pauses, shifts, protectors, badges, area weeks, streak policy".
  - Site worktree: the mirrors plus the list.

### Task 3: `StreakCalc`, the pure streak model

**Files:**
- Create: `code/tech/genailabs/tutor/StreakCalc.java`, `tools/StreakCalcCheck.java`

**Interfaces:**
- Produces:
  ```java
  public final class StreakCalc {
    public static final class Shift { public LocalDate validfrom, anchor; public int on, off; }   // anchor = a first day off
    public static final class Pause { public String id; public LocalDate from, to; public String reason; }
    public static final class In {
      public LocalDate today, since;                 // since = testu_streak_since; days before it use the legacy rule
      public Set<LocalDate> done = new HashSet<>();  // finished Daily Challenge days
      public Map<LocalDate,int[]> progress = new HashMap<>(); // day -> {answered,total}
      public Set<DayOfWeek> orgRest = EnumSet.of(SATURDAY, SUNDAY);
      public List<Pause> pauses = new ArrayList<>(); public List<Shift> shifts = new ArrayList<>();
      public int protectorsEvery = 7, protectorsMax = 2;
    }
    public static final class Out {
      public int streak, best, protectors, nextMilestone, daysAway; public boolean pausedToday;
      public Pause pause;                                     // running or next upcoming, else null
      public List<LocalDate> earns = new ArrayList<>(), uses = new ArrayList<>();
      public Map<LocalDate,String> states = new TreeMap<>();  // every day walked, plus today
    }
    public static Out compute(In in);
    public static String skipKind(In in, LocalDate d);        // "rest" | "paused" | "shiftrest" | null (legacy days: weekend -> "rest")
    public static JSONArray week(Out o, In in);               // Mon..Sun of in.today: {date,state,answered,total}
    public static JSONArray month(Out o, In in, YearMonth m); // {date,state} for each day of m
    public static Set<DayOfWeek> parseRestDays(String inSetting);  // "6,7" -> {SAT,SUN}; blank -> {}; null -> {SAT,SUN}
    public static int[] pauseLimits(Map<String,int[]> inPolicy, Collection<String> inJobroles, int inOrgMax, int inOrgYear); // most generous of org + profiles; year 0 = unlimited wins
    public static String validatePause(In in, LocalDate from, LocalDate to, int[] inLimits); // null | bad_range | past_start | too_long | year_limit | overlap
    public static final int[] MILESTONES = {3, 7, 14, 30, 60, 100};
  }
  ```
- States: `done`, `today` (finished today), `pending` (today, nothing answered), `partial` (answered some, not finished), `rest`, `paused`, `protected`, `missed`, `future`.

**Rules the tests pin** (spec §2 plus the review calls):
- The walk starts at the earliest `done` day and goes up to yesterday; today only adds to the count when it is done.
- **Legacy days** (before `since`): weekend = skip, every other day without `done` = missed. No pauses, shifts or protectors on those days.
- **Skip precedence:** paused > shift (`shiftrest`) > org rest.
  - A learner with a shift for that day ignores `orgRest` (call 3).
  - A `done` skip day still counts (+1).
- **Protectors** (call 4):
  - +1 per `protectorsEvery` counted days of the current run, capped at `protectorsMax`.
  - A break keeps the ones held.
  - A maximal block of consecutive missed days of length k (skip days inside the block don't end it) is covered only if the run > 0 and held ≥ k: then k are spent oldest-first, each day becomes `protected`, and the run continues without adding. Otherwise none are spent and the run resets to 0.
- **`daysAway`:** consecutive days ending yesterday that are missed, paused or `shiftrest` (org rest is passed over without counting, call 7). It is 0 when the learner has no `done` day at all.
- **`nextMilestone`:** the smallest `MILESTONES` value greater than `best`; 0 above 100.

- [ ] **Step 1: Write the failing `StreakCalcCheck`** with `check(name, cond)` and a final `StreakCalcCheck: all ok`. Today = 2026-11-26 (Thursday) unless noted. Cases:
  - **`basicRun`:** done Mon 23 to Wed 25, rest {} → streak 3, `states[26]=="pending"`.
  - **`todayCounts`:** add done 26 → streak 4, today state `today`.
  - **`todayNeverMissed`:** nothing today → state `pending`, streak unchanged.
  - **`partialToday`:** `progress[26]={2,8}` → `partial`.
  - **`weekendRest`:** done Fri 20 and Mon 23, orgRest {SAT,SUN} → streak 2, Sat 21 `rest`.
  - **`emptyRestDays`:** `parseRestDays("")` is empty; with done Fri 20 and Mon 23, the run breaks (21 and 22 are missed).
  - **`pauseSkips`:** pause 16–20 and done 13 + 23–25 → streak 4; 16–20 `paused`.
  - **`doneOnSkipCounts`:** done Sat 21 → it counts.
  - **`shiftRest`:** 7x7 anchored 2026-11-28 → 21–27 off (the cycle backwards); Sat/Sun are ignored for this learner.
  - **`shiftHistoryKept`:** shift A from 2026-10-01 and shift B (`validfrom` 2026-11-20) → days < 20 use A.
  - **`anchorEitherSide`:** anchors 2026-11-28 and 2026-11-14 (14 days earlier) give equal `skipKind` for every day of November.
  - **`protectorEarn`:** 14 counted days → `protectors == 2` and `earns.size() == 2`.
  - **`protectorCap`:** 21 counted days → `protectors == 2`.
  - **`protectorSaves`:** 7 counted days, then one missed workday, then done → `protected`, `uses.size() == 1`, streak 8.
  - **`protectorAllOrNothing`:** 1 held, 2 missed in a row → none spent, streak restarts.
  - **`protectorNotOnZero`:** run 0 → none spent.
  - **`legacyBeforeSince`:** `since` = 2026-11-25 and Sat 22 not done → Sat stays `rest` (legacy), streak unchanged.
  - **`daysAwayPause`:** pause 16–25 → `daysAway == 7` (the 10 days minus the 3 org-rest days, which are passed over).
  - **`daysAwayFirstEver`:** no `done` days → 0.
  - **`nextMilestone`:** best 12 → 14; best 100 → 0.
  - **`dayBoundaryOrgZone`:** `LearningEngine.challengeDate` at 2026-11-26T04:58Z in America/Lima → 2026-11-25.
  - **`pauseLimits`:** org {14,30} plus profile {21,0} → {21,0}.
  - **`validatePause`:**
    - from < today → `past_start`;
    - 15 days → `too_long`;
    - overlap with an existing pause → `overlap`;
    - 14 days with 20 used this year → `year_limit`;
    - to < from → `bad_range`;
    - a valid range → null.
  - **`weekShape` / `monthShape`:** `week` has 7 entries Mon–Sun with `answered`/`total` kept; `month(2026-11)` has 30.
- [ ] **Step 2: Run.** `sh tools/wcheck.sh StreakCalcCheck` → javac error (`StreakCalc` missing).
- [ ] **Step 3: Implement `StreakCalc`.**
  - A shift's on/off for day d: `k = floorMod(daysBetween(anchor, d), on+off)`, off when `k < off`. Pick the shift with the greatest `validfrom` ≤ d.
  - The walk is one pass over the days with `run`, `best`, `held`, `sinceEarn`; a missed block is buffered until the next counted or skip-ending day.
- [ ] **Step 4: Run.** `sh tools/wcheck.sh StreakCalcCheck` → `StreakCalcCheck: all ok`.
- [ ] **Step 5: Commit** `StreakCalc.java`, `tools/StreakCalcCheck.java`: "TestU: StreakCalc, a calendar-day streak with rest days, pauses, shifts and protectors".

### Task 4: Streak in `state.json` and the pause, shift and calendar endpoints

**Files:**
- Modify: `TestULearningModule.java` (the `state` block at lines 84–109; delete `previousWorkday`, `challengeStats`, `bestStreak` and `weekStates` after their callers move; keep `challengeStats`' `{streak, correct, total}` contract for the emails through a wrapper over `StreakCalc`).
- Create: `html/services/testu/learn/{streak,pause,shift}.{xconf,json}`. Copy `state.xconf` and its permission; the `.json` is `$json`.

**Interfaces:**
- Consumes: `StreakCalc` (Task 3); the tables from Task 2.
- Produces:
  - `protected StreakCalc.In streakInput(LearningEngine engine, MediaArchive archive, String inUserid, Collection<String> inJobroles, java.time.LocalDate inToday)`: loads `done`/`progress` (the existing `finishedChallenges`), the pauses, the shifts, `parseRestDays(setting("testu_restdays"))`, the protector settings, and `since`. `since` = `testu_streak_since`; when blank, the server saves today's date into that setting once (call 1).
  - `protected StreakCalc.Out streakFor(...)`: compute, then save each `earns`/`uses` day missing from `streakprotector` (id `<user>_<day>_<kind>`) under the engine write lock (the documented read-writes exception).
  - **`state.json`** keeps `streak` and `streakweek` (now `StreakCalc.week`). It adds `streakinfo: {best, protectors, protectorsmax, nextmilestone, pausedtoday, pause:{id,from,to,reason}|null, shift:{pattern,anchor}|null, catchup:{daysaway}|null}`, where `catchup` is set when `daysAway ≥ sizeSetting(setting("testu_catchup_mindays"),5,1,60)` and today's challenge is not finished.
  - **`streak.json?month=yyyy-MM`** (default: this month) → `{days:[{date,state}], pauses:[...all, newest first], pauseleft, limits:{maxdays,yeardays}}`.
  - **`pause.json`** POST:
    - `action=create&from&to&reason` → `{ok, pause}` or 409 `{error: <validatePause code>}`;
    - `action=cancel&id` deletes a pause that has not started yet;
    - `action=end&id` sets `endday` = yesterday, or deletes the pause when it starts today.
  - **`shift.json`** GET → `{pattern, anchor}|{}`. POST `pattern` (one of the list, or `none`) and `anchor` (a date ≥ today − 60) saves a new row with `validfrom` = today. `none` saves a row with pattern `none`, which `StreakCalc` treats as no shift from that day on.
  - **Pause limits:** `pauseLimits` over the `streakpolicy` rows (`org` plus the learner's jobroles). `pauseleft` = yearly limit minus the paused days in this calendar year (0 = unlimited → JSON `null`).

- [ ] **Step 1: Pure check.** Add `tools/StreakCalcCheck.java` case `pauseLeftYear`: pauses 2026-03-01..10 and 2026-11-16..20 with a yearly limit of 30 → 15 left. The helper is `StreakCalc.pausedDaysIn(List<Pause>, int year)`.
- [ ] **Step 2: Run.** `sh tools/wcheck.sh StreakCalcCheck` → FAIL. Implement `pausedDaysIn`, then run again → ok.
- [ ] **Step 3: Wire it.** `state.json`, the three endpoints, `streakInput` and `streakFor` as above. Badges stay as they are until Task 5.
- [ ] **Step 4: Compile.** `sh tools/wcheck.sh StreakCalcCheck LearningEngineCheck` → all ok.
- [ ] **Step 5: Live assertions** in `tools/check_streak.sh` (created in Task 9, so add them there):
  - `state.json` has `streak`, `streakweek[7]` and `streakinfo.best`;
  - a 15-day pause → 409 `too_long`;
  - a valid pause → today `paused` when it starts today;
  - `end` → yesterday stays `paused`, today `pending`;
  - a pause that overlaps another → 409 `overlap`.
- [ ] **Step 6: Commit** `TestULearningModule.java`, the new `html/services/testu/learn/*` files and `tools/StreakCalcCheck.java`: "TestU: state.json streakinfo; streak, pause and shift endpoints".

### Task 5: Badges

**Files:**
- Create: `code/tech/genailabs/tutor/Badges.java`, `tools/BadgesCheck.java`, `html/services/testu/learn/badgeseen.{xconf,json}`
- Modify: `TestULearningModule.java` (the `earned` block around line 100)

**Interfaces:**
- Produces:
  ```java
  public final class Badges {
    public static final List<String> CATALOG = List.of("first","streak3","streak5","streak7","streak14","streak30","streak60","streak100",
      "subtopic","competent","expert","fix","passed","area");
    public static final Set<String> LEGACY = Set.of("streak5");           // shown if earned, never newly earned
    public static final Set<String> CELEBRATE = Set.of("streak7","streak14","streak30","streak60","streak100","competent","expert","passed");
    public static Set<String> earnedNow(int inBest, boolean inFirst, boolean inSubtopic, boolean inCompetent, boolean inExpert,
      boolean inFix, boolean inPassed, boolean inArea);                     // ids whose condition holds now (never LEGACY)
    public static List<String> toCreate(Set<String> inEarnedNow, Set<String> inStored);
    public static JSONArray view(Map<String,JSONObject> inStored, Set<String> inOff); // CATALOG order; off ids omitted; {id, earned, earnedat, celebrated}
    public static Set<String> parseOff(String inSetting);
  }
  ```
- `state.json` `badges` = `view(...)`. Old apps read `id` and `earned` only.
- **`badgeseen.json`** POST `id` sets `celebrated=true` on the caller's own row. Unknown → 404.
- **Backfill:**
  - On a read where the learner has no `learnerbadge` rows yet, create rows for `earnedNow` plus `streak5` when the old-rule best is ≥ 5.
  - These rows get `earnedat` = now and `evidence {"backfill":true}`, and `celebrated` = true, so old wins don't fire celebrations.
- **Condition sources:**
  - `competent` / `expert`: any topic's band ≥ Competente / Experto, from the same `topics` array `state.json` already builds.
  - `area`: the `areaweek` rows from Task 8; read here, false until then.

- [ ] **Step 1: Write the failing `BadgesCheck`:**
  - `earnedNow(14, ...)` contains streak3/7/14 and not streak5 or streak30;
  - `idempotentEarn`: `toCreate({first,streak3},{first})` → `[streak3]`;
  - `offHidesNotDeletes`: `view` with off {streak3} omits it, and the stored map is unchanged;
  - `legacyShown`: a stored streak5 appears in `view` with `earned` true;
  - `catalogOrder`.
- [ ] **Step 2: Run.** `sh tools/wcheck.sh BadgesCheck` → javac error.
- [ ] **Step 3: Implement `Badges`.** Wire `state.json`: load the rows, create missing ones under the write lock, backfill, `view`. Add `badgeseen`.
- [ ] **Step 4: Run.** `sh tools/wcheck.sh BadgesCheck StreakCalcCheck` → all ok.
- [ ] **Step 5: Live assertions** (`check_streak.sh`): a learner with a finished challenge has `first` earned; two reads → one row; `badgeseen` → `celebrated` true; `testu_badges_off=first` → `first` absent, row still present (ES query).
- [ ] **Step 6: Commit:** "TestU: badge catalog, stored learner badges, never lost".

### Task 6: Catch-up in dc-v0

**Files:**
- Modify: `LearningEngine.java:3458` (`buildDailyChallenge`) and its caller at `:3279`
- Test: `tools/LearningEngineCheck.java`

**Interfaces:**
- Produces: the overload `buildDailyChallenge(Content c, Learner l, Date inNow, Map<String,Boolean> inRequired, boolean inEnrichment, int inMin, int inMax, Set<String> inLocked, int inDaysAway)`. The old signature delegates with 0.
- With `inDaysAway ≥ catchupMin`:
  - n = clamp(inMin + ceil(inDaysAway/2), 1, 15);
  - the new-question fill step is skipped;
  - cooldown and per-topic caps are kept;
  - reinforcement order = risk class first, then oldest last-answered;
  - `inputs.catchup = {daysaway, extra}`.
- The caller passes `daysAway` from the `StreakCalc` of this learner only when building a **new** set for today. The engine gets it through a new field `Learner.daysAway`, set by `TestULearningModule` before `dailyChallenge(...)`.

- [ ] **Step 1: Failing checks in `LearningEngineCheck`** on the existing fixture learner:
  - `catchupNoNew`: daysAway 7, min 1 → no item flagged new, `inputs.catchup.daysaway == 7`, `items.size() <= 5` (1 + ceil(7/2) = 5);
  - `catchupCap`: daysAway 60 → size ≤ 15;
  - `noCatchupBelowMin`: daysAway 4 → no `catchup` key;
  - `oneQuestionNoNew`: min = max = 1 with reinforcement present → its single item is not new (call 12).
- [ ] **Step 2: Run** `sh tools/wcheck.sh LearningEngineCheck` → FAIL.
- [ ] **Step 3: Implement.** `catchupMin` is read once by the caller: `sizeSetting(setting("testu_catchup_mindays"),5,1,60)`.
- [ ] **Step 4: Run** → all ok.
- [ ] **Step 5: Commit:** "TestU: Puesta al día, a reinforcement-only Daily Challenge after time away".

### Task 7: Emails follow the new skip days

**Files:**
- Modify:
  - `TestULearningModule.java:2758` `emailDueKey` (add the parameter `boolean inSkipDay`; callers pass `StreakCalc.skipKind(in, today) != null` instead of the hard-coded weekend);
  - `:3649` and `:3704` streak sentences, fed from `StreakCalc.Out`;
  - `WeeklySummaryEmail.java` streak line.
- Test: `tools/DailyChallengeEmailCheck.java`, `tools/WeeklySummaryEmailCheck.java`

- [ ] **Step 1: Failing checks:**
  - `emailDueKey(..., Saturday at EMAIL_HOUR, inSkipDay=false)` → key (Minsur with an empty rest-day setting);
  - Monday with `inSkipDay=true` → null;
  - the weekly summary streak line uses the passed `StreakCalc.Out.streak`.
- [ ] **Step 2: Run** `sh tools/wcheck.sh DailyChallengeEmailCheck WeeklySummaryEmailCheck` → FAIL. Ignore the known `DailyChallengeEmailCheck` avatar FAILs under `wcheck.sh` (cwd-relative `iris.png`); compare to the Task 1 baseline.
- [ ] **Step 3: Implement**, then run again → only the baseline FAILs remain.
- [ ] **Step 4: Commit:** "TestU emails: skip org rest, pause and shift days".

### Task 8: Area metric

**Files:**
- Create: `code/tech/genailabs/tutor/AreaMetric.java`, `tools/AreaMetricCheck.java`
- Modify:
  - `webapp/site/catalog/events/scripts/testu/computemastery.groovy` (site worktree): one line at the end, `tech.genailabs.tutor.AreaMetric.recomputeWeek(mediaarchive, new Date())`, guarded by `testu_areacompare == "true"`;
  - `TestULearningModule.java` (`state.json` `area`, and the area badge condition).

**Interfaces:**
- Produces:
  - `public static int[] AreaMetric.weekPercent(Map<String, Boolean> inMetByUser)` → `{active, met, percent}` (`percent` rounded).
  - `public static String AreaMetric.areaOf(Data inUser, LearningEngine.Learner l)` → `primaryjobrole`, else `"org"`. A `// TODO areas project` marks where the Áreas unit plugs in.
  - `public static void recomputeWeek(MediaArchive, Date)` covers active learners (an answer in the last 30 days). "Met" = every non-skipped day of this week up to yesterday is done, plus today if it's done, using each person's own `StreakCalc` skips. It saves one `areaweek` row per area for this Monday.
  - `public static JSONObject AreaMetric.forState(int[] inRow, String inLabel, int inGoal, int inPeerK)` → `{label, percent, goal, met}`, or null when `active - 1 < inPeerK`.
  - `state.json` `area` = `forState(...)` only when `testu_areacompare` is `true`; else null.
  - **Area badge** (call 5): judged on the previous week's row at read time. `percent ≥ goal` and the learner met every non-skipped day of that week → `area` earned.

- [ ] **Step 1: Failing `AreaMetricCheck`:**
  - `weekPercent` with 3 of 4 met → {4,3,75};
  - `forState` with active 5 and peerK 5 → null (4 others);
  - active 6 → non-null;
  - goal 0 → `goal` null.
- [ ] **Step 2: Run** `sh tools/wcheck.sh AreaMetricCheck` → javac error.
- [ ] **Step 3: Implement.** Wire `state.json` and the area badge input in Task 5's `earnedNow` call.
- [ ] **Step 4: Run** `sh tools/wcheck.sh AreaMetricCheck BadgesCheck` → all ok.
- [ ] **Step 5: Commit** the plugin files, plus the groovy line in the site worktree: "TestU: cooperative area metric, off by default".

### Task 9: Console streak policy endpoint and the live check script

**Files:**
- Create:
  - `html/services/testu/learn/streakpolicy.{xconf,json}` (copy the `subtopicpolicy.xconf` permission);
  - `tools/check_streak.sh` (structure, login and cleanup copied from `tools/check_learning.sh`; test user `streak.check@testu.local`; deletes every `streakpause`/`learnershift`/`streakprotector`/`learnerbadge` row of that user; restores every setting it touches).
- Modify: `TestULearningModule.java`

**Interfaces:**
- Produces:
  - `streakpolicy.json` GET → `{restdays:"6,7", pausemaxdays, pauseyeardays, areacompare, areagoal, overrides:[{jobrole, name, pausemaxdays, pauseyeardays}], canmanage}`.
  - POST with the same fields; overrides go in as a JSON string. An override without both values deletes its row.
  - Without `canManageProgression` → 403.
  - Validation:
    - `restdays` = comma ISO 1–7 or empty;
    - `pausemaxdays` 1–60;
    - `pauseyeardays` 0–365;
    - `areagoal` 0–100.
    - Failing → 400 `{error:"bad_<field>"}`.

- [ ] **Step 1: Write `check_streak.sh`** with every live assertion listed in Tasks 1, 4, 5, 6 and 8, plus these policy ones:
  - GET as admin → `pausemaxdays == 14`;
  - POST `pausemaxdays=0` → 400 `bad_pausemaxdays`;
  - an override for a jobrole → GET returns it;
  - as the learner → 403.
- [ ] **Step 2: Implement the endpoint.**
- [ ] **Step 3: Verify.**
  - `sh tools/wcheck.sh StreakCalcCheck BadgesCheck AreaMetricCheck LearningEngineCheck` → all ok.
  - The heredoc parses: `python3 -c "import ast; s=open('tools/check_streak.sh').read(); ast.parse(s.split(\"<<'PY'\n\",1)[1].rsplit('\nPY',1)[0])"` → no output.
- [ ] **Step 4: Commit:** "TestU: streak policy endpoint for the console; check_streak.sh".

### Task 10: App model and API

**Files:**
- Modify: `lib/testu/testu_learn.dart` (`LearnMeta`, `StreakDay`, new API functions)
- Test: `test/testu_learn_test.dart`

**Interfaces:**
- Produces:
  ```dart
  class Badge { final String id; final bool earned; final DateTime? earnedAt; final bool celebrated; }
  class StreakPause { final String id; final String from, to, reason; }
  class AreaLine { final String label; final int percent; final int? goal; final bool met; }
  // LearnMeta adds:
  final int best, protectors, protectorsMax, nextMilestone; final bool pausedToday;
  final StreakPause? pause; final String? shiftPattern, shiftAnchor; final int? catchupDays;
  final AreaLine? area; final Map<String,int> secondsPerQuestion; final int learnSize;
  final List<Badge> badgeList;           // `badges` (ids of earned) stays for existing callers
  int estimateMinutes(String mode, int n) // max(1, (n * secondsPerQuestion[mode] / 60).round()); defaults 90/60/60/50
  // API:
  Future<StreakMonth> fetchStreakMonth(EmeHttp http, String yyyyMm);   // {days: List<StreakDay>, pauses, pauseLeft, maxDays, yearDays}
  Future<String?> createPause(EmeHttp http, String from, String to, String reason); // null = ok, else server error code
  Future<void> cancelPause(EmeHttp http, String id); Future<void> endPause(EmeHttp http, String id);
  Future<void> saveShift(EmeHttp http, String pattern, String? anchor);
  Future<void> markBadgeSeen(EmeHttp http, String id);
  ```
- `StreakDay.state` gains `pending`, `paused` and `protected`.
- `challengeMinutes` in `testu_shell.dart` becomes `meta.estimateMinutes('dailychallenge', n)`.

- [ ] **Step 1: Failing tests:**
  - `LearnMeta.fromJson` with a full `streakinfo` / `area` / `badges` / `secondsperquestion` fixture maps every field;
  - an older-server fixture (only `streak` and `streakweek`) gives `best == streak`, `protectors == 0`, `area == null`, `estimateMinutes('learn', 6) == 9`;
  - `createPause` returns `'too_long'` on a 409 `FakeEmeHttp` response.
- [ ] **Step 2: Run** `flutter test test/testu_learn_test.dart` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit:** "TestU app: streak, badge, area and estimate model".

### Task 11: The Hoy streak card and Daily Challenge states

**Files:**
- Create: `lib/testu/testu_streak.dart` (`StreakCard`, `StreakDot`, `PauseSheet`)
- Modify: `lib/testu/testu_shell.dart` (replace `_StreakChip` at line 630 and delete its class; Daily Challenge card copy; mission card)
- Test: `test/testu_streak_test.dart`, `test/testu_mission_test.dart`

**Interfaces:**
- Consumes: `LearnMeta` (Task 10).
- Produces:
  - `StreakCard({required LearnMeta meta, required VoidCallback onOpen, required VoidCallback onPause, required VoidCallback onEndPause})`, placed above the Daily Challenge card.
  - `PauseSheet.show(BuildContext, EmeHttp, LearnMeta)` → `Future<bool>` (true when a pause was saved).

The card matches the prototype screen "1 · Hoy" for each state:
- **Pausa:** head "Streak paused until {d}" / "Racha en pausa hasta el {d}"; a "Terminar pausa" link instead of "Pausar racha".
- **Turno:** a pattern chip (when `pausedToday` is false and today's state is `rest` with a shift).
- **Protector:** "Un protector salvó tu racha" when yesterday is `protected`.
- **Rota:** streak 0, `best` shown, plus the line "Tus insignias se quedan contigo".
- **Next milestone:** the line "{n} días más para la insignia Racha de {m}" when `nextMilestone > 0`.
- **Area:** shown only when `meta.area != null`.

Daily Challenge card variants:
- **One-question set:** "Hoy solo una pregunta".
- **Catch-up** (`catchupDays != null`): the "Puesta al día" eyebrow and "Llevas {d} días fuera. Repasemos lo clave antes de seguir." The second line uses the persona's tutor name.
- **Paused or shift rest:** a secondary button, "Disponible si quieres" / "Opcional hoy".

Other rules:
- The estimate on the start button uses `estimateMinutes('dailychallenge', set size)`, never the remaining count.
- Mission card: `status == 'done'` → renders nothing. Its week dots row is removed (the streak strip shows the week); everything else is unchanged.

- [ ] **Step 1: Failing widget tests** in `testu_streak_test.dart`:
  - `activeCard` shows "12" and "2 more days for the Streak 14 badge";
  - `pausedCard` shows "End pause" and not "Pause streak";
  - `brokenCard` shows "Your badges stay with you";
  - `todayPending` has no `missed` dot for today;
  - `areaHiddenWhenNull`;
  - `areaShown` shows "68 %";
  - `noTotals`: no text matching `RegExp(r'\d+\s*/\s*\d+')` anywhere;
  - `tooltips`: every `StreakDot` has a `Tooltip`;
  - `pauseSheetTooLong`: a 15-day range shows "Up to 14 days per pause." and the button is disabled;
  - `pauseSheetSaves`: a valid range calls `createPause`.
  - In `testu_mission_test.dart`: `doneHidesCard` (status done → no "Your goal this week") and `noWeekDots`.
- [ ] **Step 2: Run** `flutter test test/testu_streak_test.dart test/testu_mission_test.dart` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** → PASS. Then run `flutter test` (the whole suite) → no new failures against the pre-task run.
- [ ] **Step 5: Commit:** "TestU app: Hoy streak card, pause sheet, Daily Challenge catch-up and one-question states".

### Task 12: Streak calendar, shift setting, badge collection and celebrations

**Files:**
- Modify: `lib/testu/testu_streak.dart` (`StreakCalendarScreen`, `ShiftScreen`), `lib/testu/testu_profile.dart` (rows; `_Stamps` replaced)
- Create: `lib/testu/testu_badges.dart` (`BadgeCollection`, `badgeCopy(id)` → name, how-to-earn sentence, icon)
- Test: `test/testu_badges_test.dart`, `test/testu_streak_test.dart`

**Interfaces:**
- **`StreakCalendarScreen(http, meta)`**: tapping the card opens it.
  - Month grid from `fetchStreakMonth`, with previous/next arrows (never past the current month), the legend, protectors, pause history with "Pausar", and a row of streak badges.
- **`ShiftScreen(http, meta)`**:
  - Options: "Sin turnos", 5x2, 4x3, 7x7, 14x14.
  - A date field "Tu próximo primer día libre", a 28-day preview strip, then `saveShift`.
- **`BadgeCollection(meta)`**: a 3-column grid in `Badges` catalog order.
  - Earned badges show their date; unearned ones are grey with the how-to sentence.
  - The legacy streak5 shows only when earned.
  - `area` shows only when `meta.area != null` or it was earned.
- **Celebrations:** after any `fetchLearnMeta`, the first badge with `earned && !celebrated && CELEBRATE.contains(id)` opens the existing celebration moment (`MilestoneSequence`), then calls `markBadgeSeen`. Other new earns show `RecognitionToast`.

- [ ] **Step 1: Failing tests:**
  - `calendarStates`: a fixture month draws `paused` / `protected` / `missed` cells with tooltips;
  - `calendarNoFutureNav`;
  - `shiftPreview`: 7x7 anchored at day 3 marks days 3–9 off;
  - `shiftSaves` (pattern posted);
  - `collectionOrder`;
  - `unearnedHowTo` shows "Reach 14 days in a row.";
  - `celebratesOnce`: the first pump celebrates and posts badgeseen; a meta with `celebrated` true does not celebrate.
- [ ] **Step 2: Run** `flutter test test/testu_badges_test.dart test/testu_streak_test.dart` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit:** "TestU app: streak calendar, shift setting, badge collection, one-time celebrations".

### Task 13: Session ends, estimates on start buttons, resume cap, dashboard cleanup

**Files:**
- Modify:
  - `lib/testu/testu_session.dart`: the `TestuDebriefScreen` footer; `resumeSavedSession:130`;
  - `lib/testu/testu_topics.dart:823,996` and `lib/testu/testu_actions.dart:48`: start labels with estimates;
  - `lib/testu/testu_dashboard.dart:168,172,1263-…,1464-…`: remove `_StreakCard` and the "You and your team" block, along with the dead helpers and demo fixtures they alone used;
  - the Daily Challenge done screen (one-question copy).
- Test: `test/testu_saved_session_test.dart`, `test/testu_session_counter_test.dart`, plus a new group in `test/testu_streak_test.dart`

**Interfaces:**
- **Debrief** for `mode` `learn` / `improve` gets two buttons:
  - "Another round of {Learn|Improve}?" / "¿Otra ronda de {Aprender|Mejorar}?", with `≈ {estimateMinutes(mode, learnSize or 10)} min`. It starts the same mode and scope; the existing new-session path is used with `topicId`/`sectionId`.
  - "Done for today" / "Listo por hoy" → back to Hoy.
  - The existing "Back to Today" button is replaced for these modes only.
- **Start buttons:**
  - Learn shows `≈ estimateMinutes('learn', meta.learnSize)` min.
  - Improve shows `≈ estimateMinutes('improve', 10)` min.
  - Onboarding's `start_session` keeps its own 3-question size: "Empezar sesión de ≈ 5 min" from `estimateMinutes('learn', 3)`.
  - The evaluation intro shows the plan's size up front with `≈ estimateMinutes('evaluation', maxquestions)` min. This is the one place a count is shown, because it is a scheduled sitting (spec §1). Test: `evaluationIntroEstimate` (20 questions → "≈ 17 min").
- **Daily Challenge done** with 1 question: "Hoy solo una. Vas al día." / "Just one today. You're caught up."
- **`resumeSavedSession`:** a saved `learn` session with more remaining items than `meta.learnSize` resumes with only the first `learnSize` remaining (call 8).

- [ ] **Step 1: Failing tests:**
  - `otraRondaLearn`: the debrief in learn mode shows "Another round of Learn?" and "≈ 9 min";
  - `listoPorHoy` pops to Hoy;
  - `dailyNoOtraRonda`: Daily Challenge mode shows no "Another round";
  - `resumeCapped`: a saved learn session with 40 remaining resumes with 6;
  - `oneQuestionDone`;
  - `dashboardNoTeam`: the dashboard has no "You and your team" and no streak card.
- [ ] **Step 2: Run** the three test files → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** → PASS, then `flutter test` → no new failures.
- [ ] **Step 5: Commit:** "TestU app: ¿Otra ronda?, per-session estimates, Learn resume cap, dashboard streak and team removed".

### Task 14: Console "Racha" panel and end-to-end verification

**Files:**
- Modify: `lib/admin/admin_api.dart` (`fetchStreakPolicy`, `saveStreakPolicy`), `lib/admin/admin_progression.dart` (a "Racha" card at the end)
- Test: `test/admin_streak_policy_test.dart`

**Interfaces:**
- Consumes: `streakpolicy.json` (Task 9).
- The panel has these controls:
  - **Rest days:** 7 weekday toggles, L–D.
  - **Pauses:** "Máximo de días por pausa" and "Días de pausa al año (0 = sin límite)".
  - **Per-profile overrides:** a table of job profiles with two optional number fields each.
  - **Area metric:** an on/off toggle, "Métrica de área (cooperativa)", plus "Meta del área (%)".
- Save posts everything; a server `bad_*` error shows inline under its field. The panel is read-only when `canmanage` is false.

- [ ] **Step 1: Failing tests:**
  - `loadsDefaults` (14 / 30, Sat and Sun on);
  - `saveBadValueShowsError` (400 `bad_pausemaxdays` → "Between 1 and 60 days");
  - `overrideRoundTrip`;
  - `readOnlyWithoutPermission`.
- [ ] **Step 2: Run** `flutter test test/admin_streak_policy_test.dart` → FAIL. Implement it, run again → PASS.
- [ ] **Step 3: Commit:** "TestU console: Racha policy panel in Progresión".
- [ ] **Step 4: End-to-end on the local server.**
  - Announce the Tomcat restart to peers first (memory `concurrent-sessions-shared-repos`).
  - The local Tomcat serves the main checkouts. Merging `feat/motivacion-ab` into them is the user's call: ask, and run the next commands only after a yes.
  - Then:
    - reindex the six new tables (eMe reindex for each searcher);
    - restart;
    - `EME_USER=… EME_PASSWORD=… plugins/testu/tools/check_streak.sh` → it ends `check_streak: all ok`;
    - `check_learning.sh` → no new FAIL against its pre-merge run.
- [ ] **Step 5: Browser check of the learner app** (debug bundle per memory `local-learner-login-otp`). Screenshots go to the user:
  - Hoy active;
  - pause sheet error;
  - calendar;
  - badges;
  - "¿Otra ronda?".
- [ ] **Step 6: Report.**
  - What ships.
  - The new settings to set per server on rollout: `testu_restdays` (Minsur: confirm with Diego whether empty), `testu_streak_since` set at deploy, and the reindex of the six tables.
  - Nothing pushed.
