# Session size, streak, pauses and badges

Date: 2026-11-30. Status: draft for Diego's approval. Branch `feat/motivacion-ab` (app-genailabs, eme-server-minsur, plugins/testu).
Builds on `2026-09-14-learning-engine.md` (modes, sessions, dc-v0), `2026-09-16-evaluation-mode-design.md`, the Minsur pre-pilot plan (`docs/minsur-prepilot-feedback-plan.md`) and the round-4 prototype (`docs/prototypes/testu-round4-prototipo.html`, Hoy streak option A "card").

## Why

The pre-pilot showed two motivation problems:

1. **Sessions felt endless.** Aprender serves every unanswered question of the scope (one topic had 125), so the learner faces a huge number and an estimate of over an hour. We already removed totals from the UI (rule: the learner never sees a question total in any mode), but the session itself is still that long.
2. **No daily habit loop.** A streak exists (workdays with the Daily Challenge finished) but it lives on the dashboard, punishes nobody's real schedule correctly (miners work weekends in shifts) and the badges are computed on the fly, never stored.

Intent, in Diego's words: about **10 minutes a day on average, 20 at most**. Reaching a topic's goal (e.g. Competente) takes extra effort at the start of a course; after that, light daily practice keeps it. Learners who want more choose another round; nobody is shown "everything that's left".

Prior art: Duolingo. What we take (their own blog/engineering posts): the daily step must be small (any lesson keeps the streak, which raised 7-day streaks a lot); breaks must be allowed (Streak Freeze, held up to two) because flexibility increases long-term practice; milestone celebrations; social features are **cooperative** (friend streaks, friends quests), not a comparison with an average.

## Goals

- Every session is short by default and shows its own time ("≈ 9 min"), never the remaining total.
- A daily streak kept by finishing the Daily Challenge, which is fair to office staff, shift workers and holidays.
- The first Daily Challenge after a long absence is a catch-up review ("Puesta al día"), because returning after 7–14 days off is the riskiest moment for memory.
- Badges are stored, never lost, and celebrated.
- The dashboard's "Tú y tu equipo · días practicados" goes away; a cooperative area metric appears next to the streak on Hoy.

## Non-goals

- **Forgetting model** (mastery decaying with time). Separate project, running in its own session (research on Duolingo Half-Life Regression and the Ebbinghaus curve). This design only leaves the hook: the catch-up review uses today's reinforcement logic and will later consume predicted recall.
- Admin-authored badges (new badge types, artwork, rules in the console). Only on/off per badge in v1.
- Leaderboards, points ranking, individual comparison with other people.
- Shift data from HR. Shifts are set by the learner.
- Level-band meaning (what happens between Competente and Experto) and subtopic icons: separate brainstorm.

## Anti-goals (would make it a failure even if it works)

- Pushing anyone to study on rest days or holidays.
- Showing a learner that they are below an average.
- Any question total, "te quedan N", or time derived from the whole bank.
- Exposing an individual's streak to colleagues.

## 1. Session size per mode

A first measurement on production (1,316 answers) turned out to be mostly seeded demo rows (only ~251 are real pre-pilot answers), so it is not used. Diego's planning figures are the defaults; the rolling org median (below) calibrates them once real usage exists:

| Mode | Questions per session | Seconds per question (default) | Typical session |
|---|---|---|---|
| Aprender (new questions) | **6** | 90 | ≈ 9 min |
| Mejorar (seen questions) | **10** | 60 | ≈ 10 min |
| Desafío diario | adaptive **1 – 15** | 60 | 1 – 15 min |
| Evaluación | the blueprint's `maxquestions` | 50 | e.g. 20 → ≈ 17 min |

Server:

- `next.json?mode=learn`: when the app sends no `size`, cap at catalog setting `testu_learn_size` (default 6, valid 1–30). Today Learn returns the whole scope unless `size` is sent. The order and the session snapshot rules are unchanged; a session never grows.
- `mode=improve`: default `size` from `testu_improve_size` (default 10, valid 1–30).
- Daily Challenge: defaults of `testu_dailychallenge_min` / `_max` become 1 / 15 (still catalog settings; dc-v0's formula and validation unchanged, `DC_DEFAULT_MIN/MAX` constants updated). A set of one question is valid and celebrated.
- Evaluation: unchanged; its size is the plan's and is shown up front (it is a scheduled sitting, not a bank total, so it does not break the totals rule).
- Time estimate: `state.json` adds `secondsperquestion: {learn, improve, dailychallenge, evaluation}` from catalog settings `testu_seconds_learn` (90), `_improve` (60), `_dailychallenge` (60), `_evaluation` (50). *Builder's call left open:* replacing the defaults with a rolling org median computed by the 15-minute `computemastery` job (same method as above, minimum 200 gaps per mode before it overrides the default).

App:

- Every start button shows the estimate for that session only: `≈ round(n × s / 60) min` with n = the session's question count (Learn/Improve: the served list size; Daily Challenge: the set size; Evaluation: the plan's size). Never a remaining total.
- End of a Learn or Improve session: debrief, then two choices: **"¿Otra ronda?"** (starts the next session of the same mode and scope) and **"Listo por hoy"**. The resume flow ("Sesión guardada" / "Retomar sesión") stays as built.
- Daily Challenge of one question: done screen says "Hoy solo una. Vas al día." (copy to refine).

## 2. Streak

**Definition.** A streak day = a calendar day (org timezone, `testu_timezone`) on which the learner finished that day's Daily Challenge. The streak is the run of streak days, where a day is **skipped** (neither counts nor breaks) when it is:

1. an org rest day (catalog setting `testu_restdays`, ISO weekday numbers; default `6,7` = Saturday and Sunday; Minsur may set empty);
2. inside a learner's planned pause;
3. a rest day of the learner's shift pattern;
4. covered by a protector (below).

Any other past day without a finished Daily Challenge breaks the streak. Today is never a break: until midnight it is "pending".

Replaces the current rule (workdays only, weekends hard-coded in `challengeStats` / `previousWorkday` / `bestStreak` / `weekStates` and the weekday checks of the emails).

**Planned pause ("Pausar racha").** The learner picks a start date (today or later) and an end date; at most 14 days (setting `testu_pause_maxdays`, default 14). Stored as a `streakpause` row (user, from, to, datecreated, reason `vacation` | `other`). Can be cancelled before it starts or ended early (the rest of the range is deleted, the past part stays). Overlapping pauses are refused. Limits are an organization policy, edited in the console (new "Racha" panel under the org settings): max days per pause (default 14), max pause days per calendar year (default 30; 0 = no yearly limit), and optionally a per-job-profile override of both (e.g. a profile with longer rotations). A learner with several profiles gets the most generous value. The pause sheet shows what is left ("Te quedan 16 días de pausa este año").

**Shift pattern ("Trabajo por turnos").** Optional, set by the learner in Profile: pattern `7x7`, `14x14`, `4x3` or `5x2` (days on × days off; list in a field XML list so an org can add patterns) and the date of their **next first day off**. From that anchor the server derives every on/off day forwards and backwards. Stored on a `learnershift` row (id = user). Changing it applies from today on; past days keep the pattern that was valid then (store `validfrom`; keep old rows). Office staff leave it empty and only use pauses. During shift rest days the Daily Challenge is still available (a learner may practise), and doing it counts as a streak day; not doing it never breaks.

**Protectores (streak freeze).** Earned automatically: one for every 7 counted streak days, holding at most 2 (`testu_protectors_max`, default 2; earning step `testu_protectors_every`, default 7). When the streak would break on a past day, a held protector is spent on it automatically (oldest missed day first) and the day is skipped. Stored: each earn and each use as a `streakprotector` row (user, day, kind earn|use) so the count is reproducible and auditable.

**Computation.** Pure function in `LearningEngine` (or a new small pure class): inputs = finished challenge days, org rest days, pauses, shift rows, protector rows, today → `{streak, best, protectors, week: [7 day states], nextmilestone, pausedtoday, pause: {from, to} | null}`. Day states for the week strip: `done`, `today`, `pending` (today, not done), `rest` (org rest / shift off), `paused`, `protected`, `missed`, `future`. Protector use is written when the streak is computed for a day that needs one (idempotent under the engine write lock, id `<user>_<day>`), so reads may create a row: an explicit, documented exception to read-only `state.json`, same pattern as lazy evaluation finalization. *Builder may instead run it in the 15-min job if that is simpler; behaviour must be the same.*

Emails (`WeeklySummaryEmail`, daily challenge email): skip org rest days, pause days and shift rest days instead of hard-coded weekends; the weekly summary's streak line uses the new streak.

## 3. Puesta al día (return review)

Trigger: the first Daily Challenge built on a day after **5 or more consecutive skipped-or-missed days** (pause, shift rest, org rest or simply absent; setting `testu_catchup_mindays`, default 5).

Selection: dc-v0 runs with the new-question share forced to 0 (reinforcement only) and n = clamp(base n + ceil(days away / 2), 1, 15). Within reinforcement, order by oldest last-answered first, then wrong / high-confidence-wrong first (existing risk classes), required topics first. `inputs` records `catchup: {daysaway, extra}`. When the forgetting model ships, it replaces this ordering with predicted recall.

App: the Hoy Daily Challenge card and the session intro say so, with the tutor name from org config: "Llevas 7 días fuera. Repasemos lo clave antes de seguir." Completing it counts as a normal streak day.

## 4. Badges

Fixed catalog in code, each with id, Spanish/English name, one-sentence tooltip (tooltip rule) and an icon:

| id | Earned when |
|---|---|
| `first` | first Daily Challenge finished |
| `streak3`, `streak7`, `streak14`, `streak30`, `streak60`, `streak100` | best streak reaches N |
| `subtopic` | first subtopic completed |
| `competent` | a topic reaches the Competente band for the first time |
| `expert` | a topic reaches Experto for the first time |
| `fix` | answers correctly a question previously answered wrong with high confidence |
| `passed` | passes an evaluation |
| `area` | the learner's area hit its weekly goal (section 5) in a week the learner also met their own Daily Challenge on every non-skipped day |

Stored: a `learnerbadge` row per earned badge (id `<user>_<badge>`, user, badge, earnedat, evidence JSON). Created once, under the write lock, when the condition is first observed (state read or answer); never deleted, so **badges are never lost**, even if the streak breaks. Existing users get their already-earned badges backfilled on first read with `earnedat` = now and `evidence.backfill = true`.

Admin: catalog setting `testu_badges_off` (comma list of badge ids) hides those badges for the org; earned rows stay. No console UI in v1 (settings are edited in the catalog settings screen).

Celebration: full-screen moment (existing celebration component) only for milestones `streak7/14/30/60/100`, `competent`, `expert`, `passed`; the others show the existing recognition toast. Each celebration shows once (`learnerbadge.celebrated` flag set by the app via a small POST, or a local marker — builder's call).

`state.json`: `badges: [{id, earned, earnedat, celebrated}]` keeps its current shape plus the new fields; unknown ids are ignored by old apps.

## 5. Area metric (cooperative)

"Tu área esta semana: 68 % cumplió su Desafío." with an optional goal line "Si llegamos a 80 %, insignia de área."

- Area = the learner's **Área** (org unit) once the separate Áreas project ships (`*-areas-design.md`). Until then: the primary job profile (`primaryjobrole`), labelled with its name; no profile: the whole org, labelled "Tu organización".
- Percentage = share of the area's active learners (at least one answer in the last 30 days) who finished the Daily Challenge on every non-skipped day of the current week so far (each person's own skips apply).
- Off by default: catalog setting `testu_areacompare` (false); the organization turns it on from its console (same "Racha" panel). Independent of `testu_peercompare`.
- Shown only when the area has at least `PEER_K` (5) other active learners; otherwise hidden. Never names, never individual values, never the learner's rank.
- Weekly goal: catalog setting `testu_area_goal` (default 80; 0 = no goal line).
- Computed by the 15-minute job into one row per area per week (`areaweek`: area, weekstart, active, met, percent), read by `state.json` as `area: {label, percent, goal, met} | null`.
- Replaces the "Tú y tu equipo" block on the dashboard (remove the block and its `daysthisweek` use; `peers.json` stays for the other figures).

## 6. Where it shows

- **Hoy:** a streak card above the Daily Challenge card (round-4 prototype option A): flame + day count, the 7-day strip with the states above, protectors held, the next badge ("3 días más para Racha de 14"), the area line, and a "Pausar racha" link. During a pause: "Racha en pausa hasta el 14 dic" and "Terminar pausa".
- **Dashboard:** streak removed from it; "Tú y tu equipo" removed.
- **Profile:** "Trabajo por turnos" setting; badge collection (earned with date, unearned greyed with how to earn it).
- **Streak detail (tap the card):** month calendar with the day states (Duolingo-style), protectors, pause history, badge row.

Every indicator gets a one-sentence Spanish tooltip. Product copy in Spanish; final wording reviewed with Diego in the prototype.

## 7. Prototype first

Before code: a clickable prototype (artifact) of the Hoy streak card in its states (active, pending today, paused, shift rest, protector used, broken, one-question day, catch-up), the pause sheet, the shift setting, the streak detail calendar, the badge collection and the "¿Otra ronda?" end screen. Diego approves it; then the implementation plan.

## Data summary (new)

Field XML in the catalog plugin + site mirror (`bin/sync-testu.sh`): `streakpause`, `learnershift`, `streakprotector`, `learnerbadge`, `areaweek`; list `shiftpattern`. `user` fields as `type="list" listid="user"` (shared-index trap). New catalog settings: `testu_learn_size`, `testu_improve_size`, `testu_seconds_*`, `testu_restdays`, `testu_pause_maxdays`, `testu_protectors_max`, `testu_protectors_every`, `testu_catchup_mindays`, `testu_badges_off`, `testu_area_goal`; changed defaults: `testu_dailychallenge_min/max`. Catalog settings live in each server's DB: the rollout must set them on staging and prod (deploy skill §5c pattern).

## Tests

- Pure checks (`tools/LearningEngineCheck.java`): streak with each skip kind, protector earn/spend order and cap, pause validation (overlap, >14 days, past start), shift derivation forwards/backwards from the anchor and across a pattern change, week-strip states, catch-up trigger and size, Learn/Improve default sizes, badge conditions and never-lost, area percent and the k-anonymity cut.
- Server checks (`tools/check_learning.sh`): endpoints for pause/shift CRUD, `state.json` streak/badges/area blocks, session sizes, settings validation and fallbacks.
- Flutter tests: Hoy streak card states, pause sheet, shift setting, estimate text ("≈ N min", never a total), "¿Otra ronda?" flow, badge celebration once.

## Calls made in review (Claude's, for Diego to check)

1. **Launch migration.** Days before the deploy date keep the old rule (workdays, weekends skipped); the new rules apply from the deploy date on, so no current or best streak shrinks overnight. No protectors are earned or spent retroactively. Badge backfill uses the old rule for past days.
2. **`streak5`.** Kept as a legacy badge: earned rows stay and still show; it is no longer earnable. New milestones are 3/7/14/30/60/100.
3. **Shift replaces org rest days.** A learner with a shift pattern gets only the shift's rest days (plus pauses and protectors); org rest days apply to learners without a pattern. Org rest days are read with today's value for every day after deploy (no history of the setting).
4. **Protectors.** Earned per 7 counted days of the current run; a break does not remove protectors already held. A protector is spent only to save a running streak (streak > 0). For a gap of k missed days: spend k protectors oldest-first only if the learner holds at least k; otherwise spend none and the streak breaks.
5. **Area badge** is judged once per week, at the end of the org-local Sunday, on the week's final percent (not the live "so far" value).
6. **Catch-up inside dc-v0.** New questions off (fill step 4 that adds new questions is skipped); cooldown and per-topic caps kept; order = risk class first, then oldest last-answered; base n = `testu_dailychallenge_min`.
7. **Catch-up trigger** counts missed, paused and shift-rest days, not org rest days. A 7x7 worker therefore gets a catch-up after every rest block, which is intended (returning is the riskiest moment). No catch-up on a learner's first ever challenge.
8. **Open Learn sessions at deploy.** On resume, a stored Learn session longer than `testu_learn_size` is served only up to that size; the rest comes in the next round.
9. **Hoy.** The new streak card replaces today's streak chip on Hoy (`testu_shell.dart`). The dashboard's `_StreakCard` is removed.
10. **Week strip** keeps the existing `partial` state (answered some, not finished).
11. **Timezone.** Streak days, skips and the email skip all use the org timezone (`challengeDate`), not the learner's own.
12. **One-question sets** carry no new question when reinforcement exists (dc-v0's `n − 1` rule). Accepted.

## Decided with Diego after review (2026-11-30)

- **Weekly objective stays, with one job.** Streak = habit (one Daily Challenge a day, any topic). "Tu objetivo de la semana" = reaching the goal: shown on Hoy below the Daily Challenge only while a required topic is below its goal; it disappears once the goal is reached (maintenance = the Daily Challenge alone). The objective card drops its own week dots (the streak strip shows the week) and keeps its 5-answers day rule, deadline, pill and actions.
- **Areas** are a separate project (org units, hierarchical, area-level topic requirements). This design only uses the fallback above.
- **Area metric** off by default (`testu_areacompare`), turned on per org in the console.
- **Pause limits** are org policy in the console, overridable per job profile.
