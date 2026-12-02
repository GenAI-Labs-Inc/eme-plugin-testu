# Forgetting model (memory decay) — design

Date: 2026-11-30. Status: approved by Diego 2026-11-30. Server shipped (plan `2026-11-30-forgetting-model.md`, merged to testu main 2026-12-01). UI and supervisor email approved on the real-look prototype 2026-12-02 (amendment below); plan `2026-12-02-forgetting-ui.md`.
Builds on: `2026-09-14-learning-engine.md` (mastery v1, dc-v0, risk classes) and `2026-11-30-streak-and-session-size-design.md` (motivacion: streak, pauses, shift pattern, Puesta al día).
Research: side-session notes `forgetting-research.md` (sources) and `prepilot-answers-findings.md`.

## Intent

"Reach the goal, then keep it." Today a level, once earned, is permanent unless a later answer is wrong. Real memory fades without practice. TestU should know what a learner has probably forgotten, especially after a 7–14-day shift break or holiday. The returning moment is the riskiest one. TestU should:

- welcome them back without punishing them;
- tell them kindly and honestly where they probably stand;
- give them a short path to be at their best before their shift.

Light daily practice should keep the level up.

The model must adapt to each person. When someone forgets a topic faster or slower than average, their predictions for that topic follow their real behaviour. Real answers always outrank predictions.

## Goals

1. Per learner × question: predicted recall today, from the real answer history (correctness, confidence, hint, difficulty, timing).
2. Personal forgetting speed per learner × topic, learned from that learner's own answers after gaps, pooled toward their overall speed and then the research default while data is thin.
3. Two topic/subtopic readings:
   - **earned level**: today's v1, unchanged;
   - **level today**: decay-aware.
   A freshness status for the learner comes from comparing them.
4. Daily Challenge, Improve and Puesta al día pick what to review using real-answer risk first and predicted recall second.
5. Readiness per required topic for the console, with alerts governed by org settings. The company decides.

## Non-goals

- No neural or trained-per-user model. The data can't support one (see Data).
- No change to how the earned level is computed or to bands/thresholds.
- No subtopic relock, ever (existing rule).
- No HR shift integration. Shifts come from the learner's own `learnershift` (motivacion design).
- No blocking of shifts or work. TestU flags; the company decides.

## Anti-goals (failure even if it "works")

- A learner comes back and sees their label dropped or a scary number. That is punishment, and Duolingo's lapsed-user data shows people quit at exactly this moment.
- A supervisor is told someone is "not ready" on a prediction alone, unless the company explicitly chose that.
- Mastery %, question totals or recall % shown to learners. Label and status only (`testu_masterydisplay=label`, no-totals rule).
- One unlucky day swings a person's forgetting speed.
- Tutor chats become part of readiness. They stay anonymous.

## Data reality (prod, read 2026-11-30)

- 1,316 `tutoranswer` rows, of which 1,065 are seeded demo accounts.
- Real data: 251 answers from 13 accounts (some internal), 2026-09-03 → 11-05.
- Only 43 repeat answers to the same question.
- Confidence is well calibrated: confident 83% correct, mostlysure 72%, notsure 34%, noidea 38%.
- Too little to fit any curve. v1 runs on published defaults plus per-person shrinkage. A global re-fit is a later tool, once the pilot has run (~Jan 2027 on).

## Research basis (short)

- **Duolingo HLR (Settles & Meeder 2016)**: needs millions of traces, and its ranking gain is tiny (AUC 0.538 vs Leitner 0.542). Not viable here.
- **Duolingo Birdbrain**: a difficulty/ability model, not a forgetting model.
- **FSRS-6 (open-spaced-repetition)**: a difficulty / stability / retrievability model with 21 published default parameters. It is the best interpretable model on the srs-benchmark (~350M reviews), and defaults lose little against fitted values. Power-law forgetting, consistent with Wixted & Ebbesen and with Murre & Dros 2015 (an Ebbinghaus replication). Chosen.
- **Hypercorrection (Butterfield & Metcalfe 2001)**: "sure but wrong" is a strong, fixable misconception. Retest it soon; it already has priority class 1.
- **Testing effect (Roediger & Karpicke 2006)**: retrieval beats restudy, so answers given with hints are weaker memory evidence.
- **Skill decay (Arthur et al. 1998; 2025 update)**: cognitive, accuracy-based knowledge decays fastest, yet half is still kept at ~6.5 months. A 14-day break means a mild drop, not a collapse. The model should show that.

## How it works

### 1. Memory state per learner × question (pure, in `LearningEngine` or a small new pure class)

Replay the learner's attempts on the question oldest first, all modes (evaluation and legacy included, the same evidence rule as mastery). The state is stability S (days until recall falls to 90%), difficulty D (1–10) and the last review time.

- **Recall** after t days: R = (1 + F · k · t / S)^(−w20). FSRS-6 default parameters (in the research notes), with F = 0.9^(−1/w20) − 1. k = personal forgetting speed (§2); k = 1 is the default.
- **Grade of an answer** (FSRS grades):
  - incorrect → **Again**;
  - correct with hint ≥ 2 → **Again**. *(My call: heavy help means retrieval failed.)*
  - correct with confidence notsure | noidea, or hint 1 → **Hard**;
  - correct with confidence confident | mostlysure and hint 0 → **Good**;
  - never Easy.
- **Initial difficulty**: FSRS D0(first grade), then +1 for expert and −1 for beginner question difficulty, clamped to 1–10. *(My call; the offsets are tunable.)*
- **Updates**: FSRS-6 success, lapse and same-day formulas, unchanged.
  - Repeated misses keep S low, so a question someone keeps getting wrong keeps coming back even after a later right answer. This is the "how they've done in real life" part.
  - A right answer after a long gap grows S most.
- Never stored per answer in v1. Recomputed from history in the 15-min `computemastery` job and on `state.json` / `next.json`, the same as mastery today. *ponytail: replay on read; volume is ~hundreds of answers per learner. Store S/D on a row only if profiling shows a cost.*

### 2. Personal forgetting speed k (learner × topic)

Only answers given ≥ 1 day after the previous answer to the same question count ("gap reviews"). For each one, the base prediction R₀ (with k = 1) is compared with what actually happened.

- **Learner overall:** k_L = (n0 + observed misses) / (n0 + Σ(1 − R₀)).
- **Learner × topic:** k_LT = (n0 · k_L + observed misses in topic) / (n0 + Σ(1 − R₀) in topic). The topic shrinks toward the learner, the learner toward 1.
- n0 = 5 (prior strength, tunable). k is clamped to 0.5–2.
- Missing more than expected → k > 1 (forgets faster). Missing less → k < 1.
- The base R₀ feeds k, so there is no circularity.
- With no gap reviews, k = 1. Pilot learners start at the research default and move only as evidence builds.
- *ponytail: a ratio estimator with shrinkage. Upgrade to a hierarchical fit or a global FSRS re-fit (w20 and initial S first) when the pilot has thousands of gap reviews: a separate offline tool, not part of v1.*

### 3. Topic and subtopic readings

- **Earned level** (`band`, `masterypercent`): v1, unchanged. Latest evidence per question. It still falls on a real wrong answer, never by time.
- **Level today** (`bandtoday`, `percenttoday`): the same weighted formula with each question's score multiplied by its predicted recall today (score × R). Wrong or unanswered questions stay 0.
- **Freshness** (`freshness`), per topic and subtopic. Margin m = setting `testu_freshness_margin` (percentage points, default 5) so the chip doesn't flip after one day. *(My call.)*
  - `al_dia`: percenttoday ≥ (lower bound of the earned band) − m;
  - `conviene_repasar`: below that;
  - `necesita_repaso`: percenttoday < (required level's lower bound) − m, only while the earned band ≥ required. A learner who never reached the required level is out of scope here; the existing `requiredgaps` covers them.
  - `null` when nothing was answered.
- **Calibration expectation** (from FSRS-6 defaults): a question answered right once has S ≈ 2.3 days, so R ≈ 0.95 after 1 day and ≈ 0.74 after 14 days. A topic mostly answered once therefore drops about one band after a 14-day break. A topic with two or more successful spaced reviews (S ≳ 10 days) stays within the margin. That is the honest outcome: early in the pilot most returning learners will see `conviene_repasar`, and the Puesta al día is how they fix it. Diego accepted this as is (2026-11-30): no softening now; revisit with pilot data. Knobs the builder may tune, only after the simulation and with Diego's OK: m, `testu_retention_target`, and the difficulty offsets. The FSRS parameters themselves stay at the defaults until a global re-fit on pilot data.
- **Unchanged rules**:
  - Unlocks, required-level pass and certifications read the earned level.
  - Readiness reads level today plus real answers (§6).
- `tutormastery` rows gain `percenttoday`, `bandtoday`, `freshness`, `forgettingk` and `computedat` (it already has some of these).

### 4. What gets reviewed first (real answers first, recall second)

The risk classes of the learning engine stay. They are real behaviour:

1. unresolved sure-but-wrong;
2. right but unsure;
3. other wrong;
4. everything else.

The recurrence multiplier stays. Predicted recall changes only:

- **inside classes 1–3**: after class and risk, a lower R comes first. It replaces "oldest last shown";
- **class 4 splits:**
  - 4a, *faded*: R < retention target, default 0.85, setting `testu_retention_target`. Ordered by R ascending;
  - 4b: the rest, by R ascending;
- **class-4 risk** = 0.5 × clamp((target − R) / target, 0, 1). Class 4 then feeds dc pressure `R`, and the `retention` capability flag turns on.

New algorithm versions: **dc-v1** (Daily Challenge), **improve-v2**. Everything else in dc-v0 stays: buckets, fill order, caps, cooldown, interleave, remediation, stored sets.

**Puesta al día** (trigger and size from the motivacion design): reinforcement only, in the dc-v1 order above, with required topics first. When it confirms the learner still knows something, S grows and freshness returns to `al_dia`. When they miss it, the earned level falls (real evidence).

**Light practice maintains.** Each successful review raises S, so a settled question returns less often. Daily Challenge reinforcement concentrates on what is fading.

### 5. What the learner sees (Spanish copy; final wording at the prototype)

- The earned label never drops by time. The status rides in the topic's existing pill, "<Nivel> · <estado>" (amendment 2026-12-02): "Competente · Al día" / "Competente · Conviene repasar" / "Competente · Necesita repaso". No %, no counts.
- **Return** has one definition everywhere (card, grace window, readiness "since the return"): the day the motivacion design's Puesta al día trigger fires (≥ `testu_catchup_mindays` consecutive skipped, missed, paused or shift-rest days). This design depends on motivacion shipping first: `learnershift`, pauses and the catch-up trigger. *(My call.)* The return card, e.g.:

  > "¡Bienvenido de vuelta! Llegaste a Competente en Ciberseguridad. Después de 14 días es normal olvidar algo: con unos 5 minutos de repaso vuelves a estar al día antes de tu turno."

  - Topics shown in order of need, each with its chip.
  - One button: "Ponerme al día".
- **After the review**, celebrate the recovery ("¡Al día otra vez!"). A drop from real wrong answers is explained as a next step ("Repasemos estos 3 conceptos"), never as a failure.
- **Pre-shift nudge** (org setting, default on):
  - On the learner's last rest day (from `learnershift`), at a set hour, IRIS sends a push/email with the review ready: "Mañana vuelves al turno: 5 minutos para ponerte al día."
  - Office staff without a shift pattern get it on the last day of a planned pause.
  - Only when something is `conviene_repasar` or worse.
- Every chip gets a one-sentence tooltip (tooltip rule), e.g. "Conviene repasar: hace tiempo que no practicas este tema y es probable que hayas olvidado algo."

### 6. Readiness and alerts (console, the company decides)

Per learner × required topic, field `upkeep` (named so it doesn't collide with MissionPlanner's goal status `ready`, which means "ready for the evaluation"): `ok` / `review` / `action`. It sits beside the goal statuses and replaces none of them. It covers only keeping a level already reached. *(My call.)*

- **Console analytics** (section/topic levels, overall level, team views, forecasts, `tutormasteryday`) keep the earned level. Level today and freshness are added as extra columns, stored from deploy on, with no backfill of past days. *(My call.)*

States:

- **`review`**: freshness `necesita_repaso`. Visible to the learner as above, and in the console.
- **`action`**: any of these:
  - (a) real answers since the return confirm the gap: earned band < required;
  - (b) no-show: the learner has not done the review within the grace window after returning. "Review done" = Puesta al día finished, or freshness back to `al_dia`. Real behaviour, not prediction;
  - (c) an unresolved sure-but-wrong on a topic marked critical, answered since the return;
  - (d) only if the org enabled it: prediction alone, e.g. `necesita_repaso` and the shift starts tomorrow with no review done.
- This fills the "Action needed / At risk" readiness states of the learning-engine spec. `person.json` `risk` gains a per-topic `upkeep` and `upkeepreason`.

**New console panel "Preparación"** (org settings):

| Setting | Values | Default |
|---|---|---|
| `testu_readiness_alerts` | off · confirmed (a, c) · confirmed + no-show (a–c) · everything (a–d) | confirmed + no-show (Diego, 2026-11-30) |
| `testu_readiness_graceday` | days after return | 2 |
| `testu_readiness_scope` | required topics · critical topics only | required |
| `testu_readiness_notify` | console only · console + email | console + email (amendment 2026-12-02) |
| `testu_preshift_nudge` | on/off + hour | on, 18:00 org time |
| `testu_retention_target` | presets Flexible 0.80 · Normal 0.85 · Exigente 0.90 (amendment 2026-12-02; the server still accepts 0.70–0.95) | 0.85 |

- **Critical topic** = new boolean `entitytopic.critical`, admin-only.
- **Transparency**: whenever alerts are not off, learners see once, and in Profile: "Tu supervisor ve tu preparación en los temas requeridos."
- **Recipients**: console users with the manager/training roles see the "Requiere atención" list.
  - **Supervisor** (amendment 2026-12-02) = `team.manager` of the learner's own Unidad (`user.team`). No parent walk-up. A Unidad without a manager keeps its alerts in the console only; Preparación shows how many Unidades have none.
  - With `testu_readiness_notify=email`, each supervisor gets at most one email a day, only when their Unidad has `action` rows not emailed before. Rows are keyed by learner × topic × return day × reason, so a row that stays `action` is emailed once.
  - Alerts never include tutor chat content.

## Constraints

- One generic product. Every behaviour is an org setting. No Minsur-only code.
- The server owns everything. The app renders `freshness` / `readiness` and never computes recall.
- Deterministic: same inputs and same now → same output, checked in `tools/LearningEngineCheck.java`.
- Settings live in each server's DB. The rollout sets them on staging and prod.
- `entitytopic.critical` and the new `tutormastery` fields need field XML plus a reindex (the ES mapping trap).
- New learner UI (chips, return card, nudge copy) gets a clickable prototype and Diego's approval before Flutter code. The console panel too.
- Pilot ~2027-01-05. This is not required for launch. The pilot answers are what will calibrate it.

## Left to the builder

- Exact FSRS-6 code: port the reference formulas and default vector; cite the version.
- Whether S/D are cached on a row (only if needed).
- The seeded demo rows (1,065 `demo.*` answers on prod and staging) are excluded from any calibration tool.
- Checks:
  - pure: grades, a decay curve against FSRS reference values, k shrinkage limits, freshness states, class 4a/4b order, dc-v1 equal to dc-v0 when every R = 1, readiness a–d with each setting;
  - server: new fields in `state.json` / `person.json`, settings validation and fallbacks.
- A small simulation script: a learner 7x7 / 14x14 with daily light practice vs none. It shows that light practice keeps `al_dia`, a 14-day gap yields `conviene_repasar` (not a two-band drop) for a well-learned topic, and the Daily Challenge size stays within limits. Use it to sanity-check the defaults before shipping.

## Amendment 2026-12-02 (UI approval on the real-look prototype)

Diego approved the prototype "Olvido: prototipos TestU (diseño real)" (artifact VPSjCuM47AksT7Mj6hGMBy v9) and these calls:

1. After real wrong answers, "Siguiente paso" never shows a lowered level. It names the concepts and says they will be back "al día en <earned level>".
2. Freshness has no separate chip: it is the second half of the existing topic pill. Pill colour = the level's colour when `al_dia`, amber for `conviene_repasar`, red for `necesita_repaso`. Tapping the pill shows a one-sentence tooltip for level + state, ending "Tu nivel ganado no baja."
3. Retention target = three presets in the console (above).
4. The pre-shift push names no topics (lock screen). The pre-shift email may name them.
5. Supervisor email is in scope now and on by default (§6 Recipients).

## Open

- None blocking. Unidades without a manager are listed in Preparación so the org can fill them.
