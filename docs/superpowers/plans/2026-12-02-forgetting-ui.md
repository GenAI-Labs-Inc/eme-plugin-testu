# Forgetting Model (UI, nudge, supervisor email) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Learners see freshness in their topic pill, a return card and the "¡Al día otra vez!" moment. They also get a pre-shift nudge. Supervisors get a daily email for new "Acción" rows. The console gets "Preparación" (settings) and "Requiere atención" (list).

**Architecture:** The server already computes `freshness`, `upkeep`, `returnday` and `readinessvisible`, and serves `upkeep.json` (plan `2026-11-30-forgetting-model.md`, merged). This plan adds:

- server: one policy endpoint, one small table (`upkeepalert`), two periodic catalog events (digest, nudge) built like `WeeklySummaryEmail`;
- Flutter: renders what the server sends and computes nothing.

**Tech Stack:** Java (eMe plugin `plugins/testu`, own git repo), json-simple, eMe field XML + ES, groovy catalog events. Flutter (`app-genailabs`, web bundles committed in eme-server-minsur).

**Spec:** `plugins/testu/docs/superpowers/specs/2026-11-30-forgetting-model-design.md`, §5–6 and the 2026-12-02 amendment.

**Approved prototype:** artifact https://claude.ai/artifact/VPSjCuM47AksT7Mj6hGMBy (v9). Its sources are the generators `gen_app.py` / `gen_con.py`. Copy them into `plugins/testu/docs/prototypes/forgetting/` in Task 0 so implementers can read the exact Spanish copy and layout.

## Global Constraints

- The prototype's Spanish copy is final: use it verbatim. English via `L(en, es)` as everywhere in the app.
- Learners never see %, counts, recall or a lowered level. Push text names no topics.
- Real TestU look: `TestuTokens` (app), `admin_theme.dart` / `admin_ui.dart` widgets (console). No new colours. Pills are outlined; the CTA is the only filled button.
- Every learner indicator gets a one-sentence Spanish tooltip (tooltip rule).
- No tutor chat content in any alert, email or list.
- One generic product: everything is an org setting. Supervisor = `team.manager` of the learner's own `user.team`, with no walk-up.
- Server owns logic; the app never computes freshness/upkeep.
- No `dart format` in app-genailabs (hand-formatted files). Run Java checks only through `tools/wcheck.sh`.
- Branches:
  - testu plugin repo: branch `feat/forgetting-ui` from `main`;
  - eme-server-minsur (bundles, field XML, events): branch and PR to `tested`;
  - app-genailabs: PR to `main`.
  - Nothing is pushed or deployed without Diego's word.
- New console sections need permission rows (`preparacion_admin`, `atencion_admin`). Add them to `permissionsapp/testu.xml` and grant them in each server DB on rollout, or the tabs vanish.

## Review Focus

1. **Supervisor is also the learner.** A manager whose own Unidad lists them: they never get their own row in the digest. Test in Task 2.
2. **The same `action` row persists for days.** It is emailed once only, keyed by user × topic × returnday × reason. If the reason changes (b → a), it counts as new. Test in Task 2.
3. **Nudge for a learner with no shift pattern and no pause.** No nudge, ever. Test in Task 4.
4. **Topic with `freshness` null** (never answered). The pill shows the plain level/"Sin empezar" as today, never "· Al día". Test in Task 6.
5. **Org sets alerts `off`.** The digest sends nothing, the nudge still works (independent setting), and the Profile notice is hidden. Tests in Tasks 2 and 8.

---

## Server (testu plugin repo + eme-server-minsur)

### Task 0: Prototype sources into the repo

- [ ] Copy `gen_common.py`, `gen_app.py` and `gen_con.py` from the session scratchpad. Path: `/private/tmp/claude-501/-Users-DSANJORGE-Code-EMEGenAILabs/93352b03-6d75-48ec-a396-509e96f97444/scratchpad/`. Destination: `plugins/testu/docs/prototypes/forgetting/`. Add a 3-line README with the artifact URL and "copy here is final".
- [ ] Commit "docs(forgetting): approved UI prototype sources".

### Task 1: Defaults, `upkeepalert` table, team + email facts on upkeep.json

**Files:** `Forgetting.java` (settings), `tools/ForgettingCheck.java`, `TestUAnalyticsModule.java` (`upkeep.json`), new `webapp/WEB-INF/data/site/catalog/fields/upkeepalert.xml` (eme-server-minsur; check where field XML loads from, CLAUDE.md §6).

**Interfaces — Produces:**
- `testu_readiness_notify` default `email`. Remove the "email behaves as console" fallback.
- Table `upkeepalert`, one row per action alert:
  - id = `<user>_<topic>_<returnday|none>_<reason>`;
  - fields `user`, `topic`, `reason`, `returnday`, `team`, `supervisor`, `firstseen` (date), `emailedat` (date, empty until emailed).
- `upkeep.json` rows gain `team` (name) and `teamid`. Top level gains:
  - `emailedtoday` (distinct supervisors with `emailedat` today, org zone);
  - `notify`;
  - `unitsnomanager` (enabled teams with action rows and no manager).

- [ ] **Step 1: Failing check.** In ForgettingCheck: `settings(empty).notify == "email"`; `settings("console").notify == "console"`; `settings("bogus").notify == "email"` with a reason.
- [ ] **Step 2:** Implement and run `sh tools/wcheck.sh ForgettingCheck`. Expected: all ok.
- [ ] **Step 3:** Field XML for `upkeepalert` (keyword ids, `not_analyzed` reason). Extend `upkeep.json` as above.
- [ ] **Step 4:** Commit "TestU forgetting: notify defaults to email; upkeepalert table; team on upkeep.json".

### Task 2: Supervisor digest (pure selection + email + catalog event)

**Files:**
- Create: `SupervisorDigest.java`, modelled on `WeeklySummaryEmail`; `tools/SupervisorDigestCheck.java`.
- Create: `webapp/site/catalog/events/scripts/testu/upkeepdigest.groovy`, a thin copy of `weeklysummaryemail.groovy`, plus its catalog event definition next to the weekly one, every 15 min.
- Modify: `TestULearningModule.java` (`upkeepDigest(archive)` entry; preview endpoint), `docs/copy/preparacion-supervisor.es.md` (copy from `gen_con.py` "correo").

**Interfaces:**
- Pure:
  ```java
  static Map<String, List<Row>> select(List<Row> inAction, Map<String,String> inUserTeam,
      Map<String,String> inTeamManager, Set<String> inEmailedIds)
  ```
  - `Row` = {id, user, name, topicid, topicname, reason, returnday}.
  - Returns supervisor → new rows.
  - Excludes: rows already in `inEmailedIds`; rows whose team has no manager; rows where supervisor == user.
- `int run()`:
  - when `notify=email` and alerts ≠ `off`: at the first run at or after 07:00 org-local each day (my call, constant `HOUR = 7`);
  - upsert an `upkeepalert` row for every current action row;
  - select;
  - per supervisor, a dedupe row in `dailychallengeemail`, id `<supervisor>_<yyyyMMdd>_upkeep`, saved before the send;
  - send via `emailShell`;
  - set `emailedat` on the sent rows.
- Recipient gate:
  - `mayReceive` with switch/allowlist settings `testu_upkeepdigest` / `testu_upkeepdigest_only` (on unless "false");
  - no role permission: being a manager is the gate.
- `GET learn/upkeepdigestpreview.json?user=<supervisor>`: same guard as the weekly preview. Returns `{eligible, rows, html}` and sends nothing.

- [ ] **Step 1: Failing checks** (`SupervisorDigestCheck`):
  - a row already emailed is excluded;
  - the same user/topic/returnday with a new reason is included;
  - a team with no manager → no entry;
  - a supervisor never receives their own row;
  - two learners in one Unidad → one entry with 2 rows.
- [ ] **Step 2:** Implement `select`. Run `sh tools/wcheck.sh SupervisorDigestCheck`. Expected: all ok.
- [ ] **Step 3:** Implement `run`, the event, the preview and the email.
  - Subject: "N personas de <Unidad> requieren acción".
  - Heading: "N personas requieren acción hoy".
  - Body, CTA "Ver en la consola" and footer verbatim from the prototype. The CTA links to the console's attention section.
  - Singular when N = 1.
- [ ] **Step 4:** Commit "TestU forgetting: daily supervisor digest for new Acción rows".

### Task 3: Readiness policy endpoint + critical topics

**Files:** `TestULearningModule.java`. Copy the `streakPolicy` / `streakPolicyJson` shape, guard and before/after audit.

**Interfaces — Produces:** `learn/readinesspolicy.json` (canManageProgression for POST; GET for any console user with `preparacion_admin`):
- GET → `{ok, canmanage, alerts, graceday, scope, notify, preshift, preshifthour, retentiontarget, margin, unitsnomanager, topics:[{id, title, required, critical}]}`.
- POST takes the same keys (any subset) plus `critical` = comma-separated topic ids, which replaces the set of `entitytopic.critical`.
  - Validate with the `Forgetting` parsers.
  - 400 with the reason on bad input.
  - `retentiontarget` accepts any 0.70–0.95 value; the console only sends 0.80/0.85/0.90.

- [ ] **Step 1:** Implement.
- [ ] **Step 2:** Extend `tools/check_forgetting.sh`:
  - GET shape;
  - POST round-trip, then restore every setting and the critical set;
  - learner role → 403 on POST;
  - `retentiontarget=0.5` → 400.
- [ ] **Step 3:** `bin/compile.sh`. Notify peers, restart local Tomcat (memory: local-tomcat-restart), run the check → all ok; `check_learning.sh` still passes.
- [ ] **Step 4:** Commit "TestU forgetting: readinesspolicy.json (Preparación settings, critical topics)".

### Task 4: Pre-shift nudge (push + email)

**Files:**
- Create: `PreshiftNudge.java`, `tools/PreshiftNudgeCheck.java`, `webapp/site/catalog/events/scripts/testu/preshiftnudge.groovy` + event every 15 min.
- Modify: `docs/copy/preparacion-supervisor.es.md` (nudge section).

**Interfaces:**
- Pure:
  ```java
  static boolean due(StreakCalc.In inIn, LocalDate inToday, int inHourNow, int inHour,
      boolean inOn, boolean inAnyNotFresh)
  ```
  - `inOn`, `inHourNow >= inHour` and `inAnyNotFresh` all true;
  - today is a skip day (`skipKind != null`: shift rest or pause) and tomorrow is not (`skipKind(tomorrow) == null`);
  - false when the learner has neither a `learnershift` nor a pause covering today.
- `run()`, per learner:
  - only when `due`;
  - dedupe row `dailychallengeemail` `<user>_<yyyyMMdd>_preshift`;
  - a `learnernotification` through `pushMission` (kind `preshift`). Text verbatim: "Mañana vuelves al turno: 5 minutos para ponerte al día.", no topics. The tap opens Hoy;
  - an email through `emailShell` naming the required topics not `al_dia`. Its CTA is "Ponerme al día". It is gated by the Daily Challenge email's `mayReceive` (my call: same audience as that email).

- [ ] **Step 1: Failing checks:**
  - rest today + work tomorrow + 18:00 + not fresh → true;
  - 17:00 → false;
  - all fresh → false;
  - setting off → false;
  - no shift and no pause → false;
  - last pause day + work tomorrow → true.
- [ ] **Step 2:** Implement `due`. Run `sh tools/wcheck.sh PreshiftNudgeCheck`. Expected: all ok.
- [ ] **Step 3:** Implement `run`, event and email. Commit "TestU forgetting: pre-shift nudge".

---

## App (app-genailabs, PR to main)

### Task 5: Models

**Files:**
- Modify: `lib/testu/testu_learn.dart` (`ScopeState`/`TopicState`), `lib/admin/admin_models.dart`, `lib/admin/admin_api.dart`.
- Tests: `test/` next to each existing model test.

**Produces:**
- `ScopeState.freshness` (String?, `al_dia | conviene_repasar | necesita_repaso | null`).
- `TestuState.readinessVisible` (bool).
- `ReadinessPolicy` (all `readinesspolicy.json` keys) and `AdminApi.readinessPolicy()` / `saveReadinessPolicy(...)`.
- `UpkeepRow` + `UpkeepList` (`upkeep.json`, including `team`, `emailedtoday`, `unitsnomanager`) and `AdminApi.upkeep()`.

- [ ] Parse tests from JSON fixtures. Unknown/absent keys → null/false/defaults, never throw. Run `flutter test test/<file>`. Commit.

### Task 6: Freshness in the topic pill + tooltip

**Files:** `lib/testu/testu_topics.dart` (`bandPill`, `bandStyle` callers, Topics row), `lib/testu/testu_dashboard.dart` and `lib/testu/testu_journey.dart` (they import `bandPill`); test `test/testu_topics_test.dart` (or the existing one covering `bandPill`).

**Interfaces:** `String bandPill(ScopeState s)` gives "<Nivel> · Al día|Conviene repasar|Necesita repaso" when `freshness != null` and label mode is on; otherwise today's output. New `({Color color, Color border}) pillTone(ScopeState s)`:
- level colour when `al_dia` or null;
- `_t.amber`/`amberBorder` for `conviene_repasar`;
- `_t.redText`/`redBorder` for `necesita_repaso`.

New `String pillTip(ScopeState s)` returns one sentence for level + state, ending "Tu nivel ganado no baja.". Copy comes from `PILLJS` in `gen_common.py`.

- [ ] **Step 1: Failing tests:**
  - competent + `conviene_repasar` → "Competente · Conviene repasar", amber;
  - expert + `al_dia` → green;
  - `freshness` null → unchanged legacy text (Review Focus 4);
  - percent mode (`learnerShowsPercent`) → unchanged.
- [ ] **Step 2:** Implement. The pill is tappable and opens the tooltip with the existing tooltip skin; the row is still tappable as before. Run the tests and `test/testu_*` → pass.
- [ ] **Step 3:** Commit.

### Task 7: Return card, "¡Al día otra vez!", "Siguiente paso"

**Files:** `lib/testu/testu_shell.dart` (catch-up card, ~:850–990), `lib/testu/testu_session.dart` (end-of-set screen); tests in the existing shell/session tests.

- [ ] **Step 1: Return card.** When the catch-up set is active (`meta.catchupDays != null`), the existing card becomes the prototype's "Regreso":
  - heading "Bienvenido de vuelta, <nombre>. Ponte al día en 5 minutos.";
  - IRIS line "Después de N días es normal olvidar algo. Tu nivel no cambia: <Nivel> en <tema> sigue siendo tuyo.";
  - required topics not `al_dia`, most-needed first (`necesita_repaso` before `conviene_repasar`), each with the Task 6 pill;
  - CTA "Ponerme al día" starts the catch-up set as the card does today.
  - Tooltip name: `client.tutor`, never hardcoded "IRIS".
- [ ] **Step 2: After the catch-up set** ends with every required topic `al_dia` (state reloaded): show "¡Al día otra vez!" with the required topics' pills and "Volver a Hoy". Otherwise show "Siguiente paso":
  - topic eyebrow, then "Repasemos estos N conceptos";
  - the concepts are the missed questions' concept titles from the set's results;
  - no level shown as lowered;
  - CTA "Empezar con <tutor>" opens the tutor on that topic.
- [ ] **Step 3:** Widget tests for each branch: catch-up active vs not; all fresh vs a miss. Commit.

### Task 8: Supervisor-visibility notice

**Files:** `lib/testu/testu_shell.dart` (one-time sheet), the Profile screen file (grep "Perfil").

- [ ] When `readinessVisible` is true and the pref `testu_readiness_notice_seen` is unset: show the notice once, then set the pref. Profile always shows the row "Tu supervisor ve tu preparación en los temas obligatorios", with the sub-line "Solo tu nivel y si estás al día. Tus conversaciones con <tutor> no se comparten." Hidden when false (Review Focus 5). Test both. Commit.

### Task 9: Console "Preparación"

**Files:**
- Create: `lib/admin/admin_readiness.dart`, `test/admin_readiness_test.dart`.
- Modify: `admin_shell.dart` (section `readiness`, label "Preparación", perm `preparacion_admin`), `admin_nav.dart` if sections are listed there.

- [ ] Build the rows from `gen_con.py` "prep", copy verbatim:
  - alerts (4 options);
  - grace stepper 0–14, with the "no se usa" warning when alerts are off/confirmed;
  - scope (2) plus a critical-topic checklist of required topics. The checklist replaces the copy "Los temas críticos se marcan en cada tema" with "Marca abajo los temas críticos." (my call: one endpoint, no per-topic editor);
  - notify (2), with the email note "N Unidades sin responsable" from `unitsnomanager`, hidden when 0;
  - pre-shift switch + hour stepper;
  - retention presets Flexible/Normal/Exigente = 0.80/0.85/0.90. Another stored value shows as a fourth read-only option "Personalizado (x %)";
  - margin stepper 0–20;
  - transparency foot line;
  - "Guardar cambios" / "Volver a los valores por defecto" / "Guardado. Se aplica en el próximo cálculo.".
  - Read-only when `canmanage` is false.
- [ ] Tests:
  - renders defaults;
  - picking Exigente sends `retentiontarget=0.9`;
  - reset restores defaults;
  - read-only hides Save;
  - `unitsnomanager=0` hides the note.
- [ ] Commit.

### Task 10: Console "Requiere atención"

**Files:** Create `lib/admin/admin_attention.dart`, `test/admin_attention_test.dart`. Modify `admin_shell.dart` (section `attention`, perm `atencion_admin`).

- [ ] Build from `gen_con.py` "aten":
  - IRIS reading sentence from the counts;
  - KPI tiles Acción (sub "correo enviado a N supervisores hoy" when `notify=email`) / Repaso / Aún no regresan (`returnday` null);
  - filter tabs Todos/Acción/Repaso with counts;
  - table Persona, Equipo, Tema, Estado pill, Motivo (reason → copy map in the prototype), Regreso ("26 nov" + "hace 4 días" / "aún no regresa");
  - foot line with the settings summary linking to Preparación;
  - order as served.
  - Respect the existing team filter (`report(team:)` pattern) if `upkeep.json` accepts `team`; otherwise filter client-side by `teamid`.
- [ ] Tests:
  - counts per tab;
  - reason copy for a–d;
  - "aún no regresa" when `returnday` null;
  - the email sub-line hidden when notify=console.
- [ ] Commit.

### Task 11: Bundles, goldens, permissions, PRs

- [ ] Add `preparacion_admin` / `atencion_admin` to `webapp/site/catalog/data/lists/permissionsapp/testu.xml`, granted like `certificaciones_admin`.
- [ ] Regenerate console shots goldens from a clean-main worktree (memory: console-shots-goldens). Rebuild the learner + console web bundles, then commit them in eme-server-minsur (no CI; deploy clones repos).
- [ ] Run everything:
  - `flutter test`;
  - `sh tools/wcheck.sh ForgettingCheck SupervisorDigestCheck PreshiftNudgeCheck`;
  - `check_forgetting.sh` and `check_learning.sh` on local Tomcat.
- [ ] Open draft PRs (testu → per repo flow, eme-server-minsur → `tested`, app-genailabs → `main`) on the "Minsur - TestU" project only on Diego's word.

## Rollout notes (deploy session, not a task)

- Reindex `tutormastery`, `tutormasteryday`, `entitytopic` (pending from the server plan), plus the new `upkeepalert`.
- Grant `preparacion_admin` / `atencion_admin` to org admin (and manager for atención) in each server DB.
- Fill `team.manager` for Minsur Unidades, or their alerts stay console-only. Preparación shows the count.
- Settings default when blank; set only org overrides.
