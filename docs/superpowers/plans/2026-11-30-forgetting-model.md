# Forgetting Model (server) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The server knows each learner's predicted recall per question, their personal forgetting speed per topic, a decay-aware "level today" with a freshness status, review order that uses it, and a per-topic `upkeep` status with org-controlled alerts.

**Architecture:** One new pure class `Forgetting` (FSRS-6 replay, recall, personal k, freshness, return day, upkeep, settings parsing) checked by `tools/ForgettingCheck.java`. `LearningEngine` gets a per-learner recall map (`Learner.recall`, filled once per load) and reads it for level today and review order; empty map = R 1 everywhere, so dc-v1 equals dc-v0. Nothing new is stored per answer: everything is replayed from `tutoranswer` on read and in `computemastery`.

**Tech Stack:** Java (eMe plugin `plugins/testu`), json-simple, eMe field XML + Elasticsearch. Pure checks run as single-file Java programs.

**Spec:** `plugins/testu/docs/superpowers/specs/2026-11-30-forgetting-model-design.md` (approved 2026-11-30). Research: side-session notes `forgetting-research.md`.

**Scope of this plan: server only.** Learner UI (chips, return card, after-review celebration, tooltips), the pre-shift nudge (its copy and sending), and the console "Preparación" panel all need clickable prototypes and Diego's approval first (spec, Constraints). Task 9 builds those prototypes; their implementation gets its own plan after approval. This plan ships the data those screens render.

**Execution:** subagent-driven (Diego, 2026-11-30): superpowers:subagent-driven-development, a fresh implementer and reviewer per task.

**Hard dependency:** the motivacion plan (`.worktrees/motivacion/.../plans/2026-11-30-streak-and-session-size.md`) Tasks 1–6 must be merged first: `tools/wcheck.sh`, `StreakCalc` (`In`, `Out.states`, `Out.daysAway`, `skipKind`), `Learner.daysAway`, the catch-up overload `buildDailyChallenge(..., Set<String> inLocked, int inDaysAway, int inCatchupMin)` and `inputs.catchup`. Those landed on testu repo branch `feat/motivacion-ab` (2026-11-30, commits f5e13a7..6ce5dfb, not merged to main). Branch this work from that branch tip (or from the integration branch once merged), in its own worktree.

## Global Constraints

- One generic product: every behaviour is an org setting; no Minsur-only code.
- The server owns everything; the app renders `freshness` / `upkeep` and never computes recall.
- Deterministic: same attempts + same `now` + same settings → same output.
- FSRS-6 default parameters, verbatim: `[0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666, 0.796, 1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542]`. Port formulas from the py-fsrs FSRS-6 reference; cite the version in a comment. Never fitted in v1.
- Earned level (`band`, `masterypercent`), unlocks, required-level pass and certifications are unchanged and never read recall.
- Learners never see %, counts or recall: only the label and the freshness chip.
- Tutor chats never feed readiness.
- New settings (catalog settings, read through `engine.setting(...)`; blank/invalid = default):
  - `testu_freshness_margin` 5 (0–20, points)
  - `testu_retention_target` 0.85 (0.70–0.95)
  - `testu_readiness_alerts` `noshow` (`off` | `confirmed` | `noshow` | `all`)
  - `testu_readiness_graceday` 2 (0–14)
  - `testu_readiness_scope` `required` (`required` | `critical`)
  - `testu_readiness_notify` `console` (`console` | `email`); `email` behaves as `console` until the supervisor mapping exists (spec, Open)
  - `testu_preshift_nudge` `on`, `testu_preshift_hour` 18 (read by the nudge plan, parsed here)
- Field XML changes go in both `plugins/testu/html/data/fields/` (if the table is defined there) and `webapp/WEB-INF/data/site/catalog/fields/`; check every place a field XML loads from (CLAUDE.md §6). Every changed table needs a manual reindex on each server.
- No `dart format`; no manual `javac` in the terminal (CLAUDE.md) beyond `tools/wcheck.sh`.
- Seeded `demo.*` answers are excluded from any calibration/simulation input.

## Review Focus

1. **Attempts with no date** (legacy rows, `at == null`): skipped by the replay; never NaN, never a crash. → Task 1 `noDateSkipped`.
2. **Answer dated after `now`** (server clock skew): elapsed clamps to 0, R = 1. → Task 1 `futureClamped`.
3. **Topic with no required level**: freshness only `al_dia` / `conviene_repasar`; upkeep `null`. → Task 3 `noRequiredNoNecesita`, Task 6 `noRequiredNoUpkeep`.
4. **Office learner with no shift and no pause** returning after ≥5 missed workdays: return day still found from missed days alone. → Task 6 `returnFromMissedOnly`.
5. **Garbage setting values** (`"abc"`, `"1.5"` for the target, unknown alert level): fall back to defaults with a reason, never throw. → Task 3 `settingsFallback`.

---

### Task 1: FSRS-6 memory state and recall

**Files:**
- Create: `plugins/testu/code/tech/genailabs/tutor/Forgetting.java`
- Create: `plugins/testu/tools/ForgettingCheck.java` (same `ok(name, pass, detail)` style as `LearningEngineCheck`; ends with `ForgettingCheck: all ok` or exits 1)

**Interfaces:**
- Consumes: `LearningEngine.Attempt` (`questionid, mode, confidence, correct, hintlevel, at`).
- Produces:
  ```java
  public final class Forgetting {
    public static final double[] W = { /* FSRS-6 defaults, Global Constraints */ };
    public static final int AGAIN = 1, HARD = 2, GOOD = 3;
    public static final class State { public double s, d; public Date last; public int reviews, lapses; }
    public static int grade(LearningEngine.Attempt a);
    public static State replay(List<LearningEngine.Attempt> inOldestFirst, String inDifficulty); // null when no dated attempt
    public static double recall(State st, Date inNow, double k);   // 1.0 when st == null
    public static double recallAfter(double s, double days, double k);
  }
  ```

- [ ] **Step 1: Write failing checks** in `ForgettingCheck`:
  - `grades`: wrong → AGAIN; correct hint 2 → AGAIN; correct `notsure` → HARD; correct `noidea` → HARD; correct `confident` hint 1 → HARD; correct `mostlysure` hint 0 → GOOD; correct `confident` hint 0 → GOOD; correct with null confidence (legacy) hint 0 → GOOD.
  - `curveReference`: `recallAfter(2.3065, 1, 1)` within 0.005 of 0.947; `recallAfter(2.3065, 14, 1)` within 0.005 of 0.742; `recallAfter(s, s, 1)` within 1e-9 of 0.9 for s ∈ {1, 10, 100}.
  - `firstGoodS`: one GOOD attempt (competent question) → `s == W[2]`.
  - `difficultyOffset`: one GOOD attempt → `d(expert) == d(competent) + 1`, `d(beginner) == d(competent) − 1`, all within [1, 10].
  - `spacedGrowth`: GOOD at day 0, GOOD at day 3 → S after > S after one GOOD; GOOD at day 0 then GOOD at day 10 → S larger than the day-3 case.
  - `lapseKeepsLow`: GOOD, AGAIN (day 3), GOOD (day 4) → S below `W[2] * 2`.
  - `sameDay`: two GOOD 10 minutes apart → S uses the same-day formula (S changes, stays < spaced-day value).
  - `noDateSkipped`: attempts with `at == null` only → `replay` returns null, `recall(null, now, 1) == 1.0`.
  - `futureClamped`: attempt dated now + 2 h → `recall` == 1.0.
  - `kFaster`: same state, `recall(k=2) < recall(k=1) < recall(k=0.5)`.

- [ ] **Step 2: Run** `sh tools/wcheck.sh ForgettingCheck` → compile error (`Forgetting` missing).

- [ ] **Step 3: Implement.** Replay all attempts of one question oldest first (all modes, evaluation and legacy included). States use k = 1 (k applies only at read time, so there is no circularity). Elapsed = fractional days between attempts; `< 1.0` day → FSRS-6 same-day stability formula; otherwise success or lapse formula with R computed at that elapsed time; lapse result capped at the previous S. Initial D = FSRS D0(first grade) ± difficulty offset, clamped [1, 10]. F = 0.9^(−1/W[20]) − 1; `recallAfter = (1 + F·k·days/s)^(−W[20])`, days clamped ≥ 0.

- [ ] **Step 4: Run** `sh tools/wcheck.sh ForgettingCheck` → `ForgettingCheck: all ok`.

- [ ] **Step 5: Commit** `Forgetting.java`, `tools/ForgettingCheck.java`: "TestU forgetting: FSRS-6 replay and recall".

---

### Task 2: Personal forgetting speed k

**Files:**
- Modify: `Forgetting.java`, `tools/ForgettingCheck.java`

**Interfaces:**
- Consumes: Task 1 (`replay`, `recallAfter`).
- Produces:
  ```java
  public static final double K_PRIOR = 5, K_MIN = 0.5, K_MAX = 2;
  public static final class Speeds { public double learner = 1; public Map<String, Double> byTopic = new HashMap<>(); }
  public static Speeds speeds(List<LearningEngine.Attempt> inAll, Map<String, String> inTopicOfQuestion, Map<String, String> inDifficultyOfQuestion);
  public double Speeds.of(String inTopicid) // byTopic value, else learner
  ```

- [ ] **Step 1: Failing checks:**
  - `noGapReviewsK1`: attempts all within one day → `learner == 1`, `of("t1") == 1`.
  - `missesRaiseK`: 6 gap reviews (≥ 1 day after the previous answer to the same question) all wrong where base R₀ ≈ 0.9 → `learner > 1` and ≤ 2.
  - `hitsLowerK`: 6 gap reviews all right after 14-day gaps → `learner < 1` and ≥ 0.5.
  - `shrinkage`: exact value for a hand-computed case: 2 gap reviews, 2 misses, Σ(1−R₀) = 0.2 → `learner == (5+2)/(5+0.2)` clamped → 1.346 (±1e-3).
  - `topicPoolsToLearner`: topic with no gap reviews → `of(t) == learner`; topic with misses only in it → `of(t) > learner`.
  - `oneBadDay`: one gap-review miss → `learner < 1.2` (anti-goal: one unlucky day).
  - `unknownQuestionIgnored`: attempts on a question not in `inTopicOfQuestion` don't move k.

- [ ] **Step 2: Run** `sh tools/wcheck.sh ForgettingCheck` → the new checks FAIL.

- [ ] **Step 3: Implement** per spec §2: for each gap review, R₀ = recall of the state replayed from the earlier attempts (k = 1) at the review time; miss = grade AGAIN. k_L = (5 + misses)/(5 + Σ(1−R₀)); k_LT = (5·k_L + misses_T)/(5 + Σ_T(1−R₀)); both clamped [0.5, 2]. `// ponytail: ratio estimator; hierarchical / global re-fit is a later offline tool`.

- [ ] **Step 4: Run** → all ok.

- [ ] **Step 5: Commit** "TestU forgetting: personal forgetting speed per learner and topic".

---

### Task 3: Recall on the learner, level today, freshness, settings

**Files:**
- Modify: `Forgetting.java`, `LearningEngine.java` (`Learner`, `topicState` at `:3811`, new `percentToday`), `TestULearningModule.java` (`load` at `:447` and `loadFor`), `tools/ForgettingCheck.java`, `tools/LearningEngineCheck.java`

**Interfaces:**
- Consumes: Tasks 1–2.
- Produces:
  ```java
  // Learner
  public Map<String, Double> recall = new HashMap<>();   // questionid -> R today; absent = 1.0
  public Forgetting.Speeds speeds;                       // null until annotated
  // LearningEngine
  public static void annotate(Content c, Learner l, Date inNow);  // fills recall + speeds for every question in c
  public static int percentToday(Collection<Question> inScope, Learner l); // percent() with score × R
  // Forgetting
  public static final class Settings { public int margin = 5, graceDays = 2, preshiftHour = 18;
    public double target = 0.85; public String alerts = "noshow", scope = "required", notify = "console";
    public boolean preshift = true; public List<String> reasons = new ArrayList<>(); }
  public static Settings settings(Function<String, String> inSetting);
  public static String freshness(Integer inPercentToday, String inBand, String inRequired, int inCompetentmin, int inExpertmin, int inMargin);
  // "al_dia" | "conviene_repasar" | "necesita_repaso" | null
  ```
- `topicState` (topic and each section) adds `percenttoday`, `bandtoday`, `freshness`; the topic adds `forgettingk` (`speeds.of(t.id)`, 2 decimals). These reach `state.json` and `person.json` as-is. Same thresholds as the earned band for `bandtoday`.

- [ ] **Step 1: Failing checks:**
  - ForgettingCheck `freshnessStates` (competentmin 60, expertmin 85, margin 5): band competent, pt 56 → `al_dia`; pt 54 → `conviene_repasar`; required competent, pt 54 → `necesita_repaso`; band expert, required competent, pt 82 → `al_dia` (≥ 85 − 5), pt 78 → `conviene_repasar` (not `necesita_repaso`: 78 ≥ 60 − 5); band null → null.
  - `noRequiredNoNecesita`: required null, pt 10, band competent → `conviene_repasar`.
  - `belowRequiredOutOfScope`: band beginner, required competent, pt 20 → not `necesita_repaso` (requiredgaps covers it).
  - `settingsFallback`: `settings(id -> "abc")` → all defaults, `reasons` non-empty; target "1.5" → 0.85; alerts "maybe" → `noshow`; margin "7" → 7.
  - LearningEngineCheck `percentTodayNoRecall`: empty `recall` → `percentToday == percent` for the fixture.
  - `percentTodayDecays`: fixture learner all GOOD 14 days ago, `annotate` at NOW → `percentToday < percent` and `percent` unchanged.

- [ ] **Step 2: Run** `sh tools/wcheck.sh ForgettingCheck LearningEngineCheck` → FAIL.

- [ ] **Step 3: Implement.** `percentToday` = the same integer-exact weighted sum as `percent()` with each question's score × R (round per question to 1/400 first so it stays deterministic). `annotate` groups `l.attempts` by question, replays, stores R = `recall(state, now, speeds.of(q.topicid))`. Call `annotate(content, learner, new Date())` after `applyProfiles` in `load` and `loadFor`. `freshness`: lower(band) = 0 | competentmin | expertmin; `necesita_repaso` wins over `conviene_repasar`.

- [ ] **Step 4: Run** → all ok, and the existing LearningEngineCheck cases still pass.

- [ ] **Step 5: Commit** "TestU forgetting: level today and freshness in state.json".

---

### Task 4: Stored columns: `tutormastery`, `tutormasteryday`, `entitytopic.critical`

**Files:**
- Modify: `webapp/WEB-INF/data/site/catalog/fields/tutormastery.xml`, `tutormasteryday.xml`, `entitytopic.xml` (plus any `plugins/testu/html/data/fields/` copies; grep all places first)
- Modify: `LearningEngine.java` (`Topic` gains `critical`; `loadContent`; `recomputeMastery` `:3978`; `masteryRow` `:4142`; `saveMasteryHistory` `:4053`)

**Interfaces:**
- Produces: `Topic.critical` (boolean, from `entitytopic.critical`, "true" = true). Row fields `percenttoday` (number), `bandtoday` (list `masterylevel`), `freshness` (text, keyword), `forgettingk` (number, `datatype="double"`) on `tutormastery` and `tutormasteryday`. `topicState` adds `critical`.

- [ ] **Step 1: Add the fields** (same property shape as `masterypercent` / `band`; `critical` = `type="boolean"`, admin-editable, es label "Crítico"). Check the new ids collide with no differently-analyzed field of the same id elsewhere (CLAUDE.md §6).
- [ ] **Step 2: Wire.** `recomputeMastery` builds the content once, then per user `annotate(c, learner, now)` before `masteryRow`; `masteryRow` writes the four fields. `saveMasteryHistory` writes them only on the row of today's org-local day; past rows keep whatever they hold (no backfill, spec §6).
- [ ] **Step 3: Verify locally.** `bin/compile.sh`; restart the local Tomcat per the local-ops notes (tell concurrent sessions first); reindex `tutormastery`, `tutormasteryday`, `entitytopic`; run the recompute endpoint; then the existing `tools/check_learning.sh` → passes, and a `tutormastery` row of the check user has `percenttoday` and `freshness`.
- [ ] **Step 4: Commit** "TestU forgetting: store level today, freshness and k; entitytopic.critical". Note "reindex tutormastery, tutormasteryday, entitytopic" in the commit body.

---

### Task 5: Review order: dc-v1, improve-v2, catch-up

**Files:**
- Modify: `LearningEngine.java` (`risk` `:2664`, `improveOrder` `:2695`, `buildDailyChallenge` `:3458` incl. the motivacion catch-up overload, `DC_VERSION`, session `algorithmversion` `:2793`), `tools/LearningEngineCheck.java`

**Interfaces:**
- Consumes: `Learner.recall` (Task 3), `Forgetting.Settings.target`.
- Produces: `DC_VERSION = "dc-v1"`; Improve sessions save `algorithmversion = "improve-v2"` (other modes unchanged); `risk(Question q, Learner l, double inTarget)` (old 2-arg overload delegates with 0.85); `improveOrder(Learner l, Function<Question,String> inBandOf, Map<String,Boolean> inRequired, double inTarget)` (old overload delegates with 0.85). `buildDailyChallenge` gains a trailing `double inTarget` on the full overload; old overloads delegate with 0.85. `inputs.flags.retention = true` when any reinforcement item is class 4a.

- [ ] **Step 1: Failing checks:**
  - `dcV1EqualsV0WithoutRecall`: fixture learners from existing dc checks with empty `recall` → identical item lists to the current output (capture current output in the check before changing the code).
  - `class4RiskFeedsR`: all class 4 with R = 0.6, target 0.85 → `inputs.R == 0.5 × clamp(mean risk)` and > 0; with R = 1 → `inputs.R == 0`.
  - `fadedFirst`: two class-4 questions R 0.95 and R 0.7 → the 0.7 one comes first; a class-3 question still precedes both.
  - `recallInsideClass`: two class-1 questions, equal risk → lower R first.
  - `retentionFlag`: a 4a item selected → `flags.retention == true`; none → false.
  - `catchupRequiredFirst`: catch-up set (daysAway 7) with a required and a non-required topic, same class/R → required item first.
  - `improveVersion`: an Improve session saved → `algorithmversion == "improve-v2"` (pure check on the version helper if the save path is not pure).

- [ ] **Step 2: Run** `sh tools/wcheck.sh LearningEngineCheck` → FAIL.

- [ ] **Step 3: Implement.** Risk class 4 = 0.5 × clamp((target − R)/target, 0, 1) (recurrence multiplier unchanged for 1–3). Comparator: class, class-4 sub-bucket (4a R < target, then 4b), −risk, required first, harder first (unchanged), **R ascending** (replaces oldest-last-shown), then topic order, position, id. Catch-up reinforcement: same comparator prefixed by required-first (replaces the motivacion "risk class, then oldest last-answered"). Everything else in dc-v0 stays (buckets, fill order, caps, cooldown, interleave, remediation, stored sets). Callers read `target` once from `Forgetting.settings(this::setting)`.

- [ ] **Step 4: Run** → all ok (old dc checks included).

- [ ] **Step 5: Commit** "TestU forgetting: dc-v1 and improve-v2 review order".

---

### Task 6: Return day and upkeep (pure)

**Files:**
- Modify: `Forgetting.java`, `tools/ForgettingCheck.java`

**Interfaces:**
- Consumes: `StreakCalc.In`, `StreakCalc.Out.states`, `StreakCalc.skipKind` (motivacion Task 3).
- Produces:
  ```java
  public static LocalDate returnDay(StreakCalc.Out o, StreakCalc.In in, int inMinDays); // null = no return / still away
  public static final class TopicFacts {
    public String freshness, band, required; public boolean critical;
    public boolean wrongSinceReturn, unresolvedHciSinceReturn, catchupFinished;
  }
  public static String[] upkeep(TopicFacts f, LocalDate inReturn, LocalDate inToday, boolean inWorkTomorrow, Settings s);
  // {upkeep, reason}: upkeep "ok" | "review" | "action" | null; reason "a" | "b" | "c" | "d" | "freshness" | null
  ```

- [ ] **Step 1: Failing checks** (today 2026-11-26 unless noted, mindays 5):
  - `returnAfterShift`: 7x7 shift off 2026-11-12..18, back on 19 → `returnDay == 2026-11-19`.
  - `returnFromMissedOnly`: no shift, no pause, org rest Sat/Sun, missed Mon 16..Fri 20 (5 workdays), done Mon 23 → `2026-11-23`.
  - `stillAway`: away block runs to yesterday → `returnDay == today` (the catch-up trigger day).
  - `shortGapNoReturn`: 4 missed workdays → null.
  - `upkeepOk`: freshness `al_dia`, band ≥ required → `ok`.
  - `upkeepReview`: `necesita_repaso`, no return → `review`, reason `freshness`.
  - `actionA`: return set, band < required, `wrongSinceReturn` → `action`, `a`.
  - `actionB`: alerts `noshow`, today − return ≥ 2, not caught up, freshness `conviene_repasar` → `action`, `b`; same with alerts `confirmed` → not `b`.
  - `reviewDoneClearsB`: `catchupFinished` or freshness `al_dia` → no `b`.
  - `actionC`: critical, `unresolvedHciSinceReturn` → `action`, `c`; not critical → not `c`.
  - `actionDOnlyWhenAll`: `necesita_repaso`, `inWorkTomorrow`, not caught up → `action`, `d` with alerts `all`; `review` with `noshow`.
  - `alertsOff`: alerts `off` → never `action`.
  - `scopeCritical`: scope `critical`, topic not critical → null.
  - `noRequiredNoUpkeep`: required null → null.

- [ ] **Step 2: Run** `sh tools/wcheck.sh ForgettingCheck` → FAIL.

- [ ] **Step 3: Implement.** `returnDay`: walk `states` back from yesterday; an away block = consecutive days that are missed, protected, paused or `skipKind == "shiftrest"`; org-rest days are passed over without counting or ending the block (same rule as `daysAway`). The latest block with ≥ minDays counted days → return = the first day after it that is neither in the block nor org rest; today if the block runs to yesterday. Upkeep precedence: a > c > b > d > `review` (freshness `necesita_repaso`) > `ok`; alert levels gate a/c (`confirmed`+), b (`noshow`+), d (`all`).

- [ ] **Step 4: Run** → all ok.

- [ ] **Step 5: Commit** "TestU forgetting: return day and upkeep rules".

---

### Task 7: Upkeep in person.json, the console list and state.json

**Files:**
- Modify: `TestUAnalyticsModule.java` (`person.json` risk block `:1810-1858`; new `upkeep.json`), `TestULearningModule.java` (`state.json`), the module's endpoint registration (copy how `person.json` is registered/guarded)

**Interfaces:**
- Consumes: Tasks 3–6; `StreakCalc` input built the way motivacion Task 4 builds it for `state.json` (reuse that builder; do not duplicate).
- Produces:
  - `person.json` `risk.requiredtopics[]` each gains `freshness`, `percenttoday`, `upkeep`, `upkeepreason`; `risk` gains `returnday` (yyyy-MM-dd | null). Earned `band`/`masterypercent` unchanged.
  - `GET upkeep.json` (manager/training console users, same permission guard as the team views of person.json): `{ok, settings:{alerts, scope, graceday}, rows:[{user, name, topicid, topicname, upkeep, upkeepreason, freshness, returnday}]}` for `review` and `action` only, `action` first, then return day ascending. No chat content, ever.
  - `state.json` gains `readinessvisible: true|false` (alerts ≠ `off`) for the one-time "Tu supervisor ve tu preparación en los temas requeridos." notice (rendered by the UI plan).

- [ ] **Step 1: Implement** the facts per required topic: `wrongSinceReturn` = an incorrect attempt on a topic question at/after the return day's org-local start; `unresolvedHciSinceReturn` = a question in `l.unresolvedHci` answered since the return; `catchupFinished` = a `dailychallengeset` of the user with `inputs.catchup` and `localdate ≥ returnday` whose items are all done (`challengeItemDone`); `inWorkTomorrow` = `skipKind(tomorrow) == null`.
- [ ] **Step 2: Extend the live check.** Create `tools/check_forgetting.sh` (structure, login, cleanup copied from `tools/check_learning.sh`; test user `forget.check@testu.local`; restores every setting it touches; deletes every row it writes). Asserts: `state.json` topics carry `percenttoday`/`bandtoday`/`freshness`/`forgettingk`; `person.json` required topics carry `upkeep`; `upkeep.json` refuses a learner-role user and answers a manager; setting `testu_readiness_alerts=off` → no `action` rows; invalid `testu_retention_target` → still 200. If the harness cannot write a backdated `tutoranswer`, assert shape and settings only and say so in the run output.
- [ ] **Step 3: Run** `bin/compile.sh`, restart local Tomcat (notify concurrent sessions), `EME_USER=... EME_PASSWORD=... sh plugins/testu/tools/check_forgetting.sh` → all ok; `tools/check_learning.sh` still passes.
- [ ] **Step 4: Commit** "TestU forgetting: upkeep in person.json, upkeep.json, readiness notice flag".

---

### Task 8: Simulation script (defaults sanity check)

**Files:**
- Create: `plugins/testu/tools/ForgettingSim.java` (pure, prints a table; no assertions beyond the three below)

- [ ] **Step 1: Write** the simulation: one topic of 10 competent questions; learners (a) 7x7 with a 3-question Daily Challenge every work day, (b) 14x14 same, (c) 14x14 with no practice on rest days and all-GOOD history of one answer per question, (d) same as (c) but two spaced GOOD answers per question. Print per day: percent, percenttoday, freshness, dc-v1 size.
- [ ] **Step 2: Assert** and run `sh tools/wcheck.sh ForgettingSim`: (a) stays `al_dia` every day; (d) after the 14-day break is `al_dia` or `conviene_repasar`, never a two-band drop; dc-v1 size stays within [min, max] every day. Record the (c) result (expected `conviene_repasar`, spec §3 calibration) in the run output.
- [ ] **Step 3: Commit** "TestU forgetting: simulation of shift patterns against defaults". Paste the printed table into the PR description for Diego.

---

### Task 9: Prototypes for the learner and console screens (approval gate)

**Files:**
- Create: a clickable prototype (HTML artifact, per the prototype-first rule) covering: earned label + freshness chip with tooltips; the return card ("¡Bienvenido de vuelta! …", topics by need, "Ponerme al día"); after-review "¡Al día otra vez!"; the next-step copy after real wrong answers ("Repasemos estos 3 conceptos"); the pre-shift nudge (push + email); the console "Preparación" settings panel and the "Requiere atención" list fed by `upkeep.json`.

- [ ] **Step 1: Build** the prototype with the Spanish copy from the spec §5–6, using the real `state.json` / `upkeep.json` shapes from Tasks 3 and 7. No %, no counts for learners.
- [ ] **Step 2: Share** it with Diego and stop. Learner UI, nudge sending and the console panel get their own plan (superpowers:writing-plans) after he approves.

---

## Rollout notes (not a task; for the deploy session)

- Reindex `tutormastery`, `tutormasteryday`, `entitytopic` on staging and prod.
- Settings live in each server's DB; set them only if the org wants non-defaults (defaults apply when blank).
- Pilot ~2027-01-05; this is not required for launch.
