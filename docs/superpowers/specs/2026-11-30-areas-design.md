# Unidades organizativas (org units)

Date: 2026-11-30. Status: approved by Diego 2026-11-30. Builds on `2026-09-16-job-profiles-design.md` (job profiles, `topicrequirement`, merge rules), `2026-09-23-certifications-design.md` and `2026-10-05-mission-agent-design.md` (extra `topicrequirement` fields). Consumer: `2026-11-30-streak-and-session-size-design.md` §5 (area metric), which links to this file by its `*-areas-design.md` name.

## Why

Today a person is grouped only by job profile (what they do). Organizations also think in where people sit: Gerencia de Operaciones → Mina → Perforación. An intern in Finanzas and an intern in Mina share the profile "Practicante" but need different topics, and "your area this week" needs a group that means something to the learner. SAP SuccessFactors, Oracle HCM and Workday all keep the job and the org unit apart. LMSs (Cornerstone, Docebo) assign learning to an org unit "and everything below it", and membership follows the HR feed.

## Decisions (Diego, 2026-11-30)

- The entity is called **Unidad** (Unidad organizativa / Org unit), not "Área": "Área" is one of its levels.
- **Unidad = the existing `team` table**, relabelled. It already has the tree (`parent`), `manager` (manager scope = own unit + descendants, `TestUTeamModule.managedTeams`), `location`, `costcenter`, `enabled`, one unit per user (`user.team`), the analytics filter, the user import column and the Personas console tree. It is ours (added 2026-09-09), built on eMe's generic catalog table and module CRUD. No new tree.
- **Levels:** each unit may carry a level label from a per-organization list (Minsur: Gerencia, Área, Equipo; another client: VP, Departamento, Célula). Labels only; the tree carries the rules.
- **Topic requirements** can target a job profile (as today), a unit, or an eMe group. Unit rows apply to that unit and every unit below it. A person's assignment merges all of them with the existing job-profile merge rules.
- **eMe Groups stay security**, not the org chart. Reason: `group` is core eMe (flat: id, name, enabled, permissions; `user.groups` drives page permissions, `viewgroups` search security, `administrators` bypass). Adding a parent would fork core security, and every HR-feed move would become a permission change. Groups are allowed only as an extra, hand-made audience for requirements (same use topics already make of `viewgroups`).
- Generic product: nothing Minsur-specific; no unit data = today's behaviour exactly.

## Non-goals

- Rule-based audiences ("Unidad = Finanzas AND perfil = Practicante"). Profile + unit + group covers the known cases; revisit when a client asks.
- Matrix orgs (a person in two units), positions (seat-level objects), effective-dated org history. One unit per person, current state only.
- Renaming internal ids: table, field and endpoint ids stay `team` (no Elasticsearch remapping/reindex of `user.team`). Only labels change.
- Per-unit pause limits (streak spec): a later extension; this design only makes it possible.

## Data

- `team` (unchanged ids): add `unitlevel` (single, `type="list" listid="unitlevel"`, blank allowed). Field id `unitlevel`, not `level`: `level` is already mapped both as a list and as a number in other tables (CLAUDE.md §6).
- New list `unitlevel` (`id`, `name`, `ordinal`): the organization's level labels, ordered top-down. Empty by default. Not deletable while a unit uses it.
- `topicrequirement`: add `team` (`type="list" listid="team" indextype="not_analyzed"`, same mapping as `user.team`) and `usergroup` (`type="list" listid="group"`; new id, `group` exists elsewhere with a different declaration). Exactly one of `jobrole`, `team`, `usergroup` is set per row. Row ids: `<jobrole>_<topic>` (unchanged), `team-<team>_<topic>`, `group-<group>_<topic>`. All other row fields (position, requiredlevel, mandatory, requiresprevious, afterfinish, evaluation, certification, withindays) mean the same on every kind of row.
- Rollout: field XMLs in every place they load from (plugin `html/data/fields`, `webapp/WEB-INF/data/site/catalog/fields`), then reindex `team` and `topicrequirement` on each server.
- Audit: `unit.save` / `unit.delete` (existing team audit events keep their names if already written), `requirement.save` with target kind.

## Engine (`LearningEngine`)

- *Sources of learner u*, in this order (order = assignment order):
  1. primary job profile;
  2. u's unit chain from the root down to u's own unit (org-wide topics first, then Gerencia, Área, Equipo);
  3. extra job profiles, by name;
  4. u's eMe groups that have requirement rows, by name.
- *Assignment* = ordered union of the sources' rows, each source's rows by position. Merge exactly as job profiles today: first occurrence keeps order, `requiresprevious` and "previous topic"; `requiredlevel` strictest; `mandatory` if any; `afterfinish` keep if any. Certification / evaluation / deadline fields merge as their specs already say for two profiles.
- "Previous row of the same source" generalises the job-profile rule: the previous row is within the same profile, the same unit, or the same group.
- Disabled units (`enabled=false`) stay in the chain for structure but contribute no rows.
- A cycle in `parent` stops at the first repeated unit (same guard as `managedTeams`).
- Moving a person to another unit changes their assignment on the next read; evidence (answers, mastery, certifications) is untouched. Topics that leave the assignment simply stop being required.
- No sources with rows → today's fallback (`assignment_data_unavailable`), unchanged.
- `state.json` per topic: keep `profile` / `profilename` (filled only for profile rows, for old apps) and add `source: {kind: profile|unit|group, id, name, level}`. Top-level adds `unit: {id, name, level}` and `unitpath: [{id, name, level}]` root → leaf.
- `person.json` required topics: add `source` the same way.
- One assignment for everything: every place that today reads profile rows directly (`requiredLevel(topic, jobroles)` callers in `TestULearningModule` recommendation, `WeeklySummaryEmail`, `LearningEngine`, analytics `requiredgaps`, certifications) switches to the merged assignment, so unit and group rows count everywhere. Analytics and certification unit filters keep today's subtree behaviour (`teamSubtree`).
- Groups as sources: only groups that have requirement rows count. The console's group picker hides eMe system groups `administrators` and `guests`. Learners only: a person without learner access gets no group-derived topics (same population rule analytics already uses).
- Deadlines (`withindays` → `learnertarget`): written by the TestU paths that change an assignment (unit change in `saveuser` / `importusers`, `saveteam` rows, units import re-parenting, group requirement saves), and reconciled by the existing 15-minute job for everything else (e.g. someone added to a group in eMe's own user manager, which has no TestU hook). Existing targets never move.

## Area metric (streak spec §5)

A unit's people = its members plus everyone in the units below it (subtree), so a Gerencia whose people all sit in child units still counts them; `areaweek` is keyed by unit id over that subtree. Group = the learner's own unit. If it has fewer than `PEER_K` (5) other active learners, walk up to the parent until one has enough; none qualifies → the whole organization. Label = "Tu <level in lowercase>" (e.g. "Tu área", "Tu equipo") or "Tu unidad" when the unit has no level, "Tu organización" for the org fallback. No unit → the streak spec's current fallback (primary job profile, then the org). The 15-minute job writes `areaweek` per unit that is actually used, keyed by unit id. This replaces the streak spec's "Área once the separate project ships" placeholder.

## Endpoints (`services/testu/personas/`)

- `teams.json`: each unit adds `unitlevel`, `levelname`, `rows` (its requirement rows, same shape as `profiles.json` rows); top-level adds `levels: [{id, name, ordinal}]`.
- `saveteam.json`: accepts `unitlevel` and optional `rows` (JSON array, same validation as `saveprofile.json`; replaces the unit's row set). personas_manage.
- `deleteteam.json`: also deletes the unit's requirement rows (existing cascade/lift behaviour unchanged).
- `savelevels.json` (new, personas_manage): full ordered list of levels; refuses to drop a level in use (409 `level_in_use {units}`).
- Group requirements: `grouprequirements.json` (GET) / `savegrouprequirements.json` (POST `group`, `rows`), personas_manage. Groups themselves are still created and joined in eMe's own user manager.
- Units import (HR feed): CSV through eMe's `DataImportModule` (same pattern as `importusers`), columns `id`, `name`, `parent` (id), `unitlevel` (id or name), `manager` (user id or email), `location`, `costcenter`. Upsert by id; parents may appear after children in the file. Users keep coming in through `importusers.json` with the existing `team` column.
- Manager scope: unchanged (`managedTeams`).
- Who edits requirement rows (Diego, 2026-11-30): permission-based. New permission `unitrequirements_manage` guards unit and group requirement rows (`saveteam` `rows`, `savegrouprequirements.json`). The org admin role has it by default; an organization may grant it to other roles. Scope (my call): a holder who also has org-wide personas scope edits any unit and group; otherwise only units in their `managedTeams` subtree, and no group rows. Without it the console shows the rows read-only. Unit structure (name, parent, level, manager) stays under `personas_manage`. Rollout: add the permission row and grant it to the org admin role in each server's DB (console permissions are per-server data).

## Admin console (`app-genailabs/lib/admin/`)

- Personas (`admin_people.dart`): every "Equipo / Sin equipo / Equipo padre" label becomes "Unidad / Sin unidad / Unidad superior". The rail tree shows each unit's level label as a small caption.
- Unit editor (the team head above the roster): adds a Nivel dropdown and a "Temas requeridos" section that reuses the job-profile topic table from `admin_profiles.dart` (extract the table widget; do not copy it), with a hint "Aplica también a las unidades de abajo".
- "Niveles" small editor (ordered list, add/rename/reorder/delete) reachable from the rail's unit section header.
- Group requirements: a "Grupos" section in the rail listing only groups that have rows, plus "Asignar temas a un grupo".
- Person sheet: shows the unit path ("Minsur › Gerencia de Operaciones › Mina › Perforación").
- Every new indicator gets a one-sentence Spanish tooltip.
- Per the prototype-first rule, the console changes get a clickable prototype and Diego's approval before Flutter code.

## Learner app

- Topic row / topic home: "Requerido: Competente · de tu área Mina" (source name with its level), alongside the existing "de tu perfil Practicante".
- No other learner changes; the streak card's area line uses the label above.

## Tests

- `tools/LearningEngineCheck.java`: source order (primary, unit chain root→leaf, extras, groups); unit rows inherited by descendants; merge across a profile and a unit (strictest level, mandatory if any, keep beats remove, first occurrence keeps gate); `requiresprevious` within a unit; disabled unit contributes nothing; parent cycle terminates; moving units changes the assignment only; no rows anywhere = today's fallback output.
- Area-metric walk-up: own unit large enough; walk to parent; org fallback; label per level.
- `tools/check_learning.sh`: `saveteam` with rows and level, `savelevels` 409 in use, `deleteteam` removes rows, group requirement endpoints 403 for learners, units CSV import (forward parent references, level by name), `state.json` `source` / `unitpath`.
- Flutter: one widget test for the unit editor's topic table save payload.

## Build order

Units, levels, requirement rows and the console ship on their own (branch from the current base). The area-metric section is a small follow-up patch applied after both this and the streak branch (`feat/motivacion-ab`) land; until then the streak spec's profile/org fallback stands.

## Left to the builder

- Exact console layout within the prototype Diego approves.
- Whether the units import is a separate screen or a second file type in the existing import dialog.
- Caching the unit chain per request (tens to hundreds of units; recompute is fine).
