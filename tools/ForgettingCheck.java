import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import tech.genailabs.tutor.Forgetting;
import tech.genailabs.tutor.LearningEngine;
import tech.genailabs.tutor.LearningEngine.Attempt;
import tech.genailabs.tutor.StreakCalc;

/**
 * Pure checks of the FSRS-6 memory replay and recall (no server). Run: sh tools/wcheck.sh ForgettingCheck
 */
public class ForgettingCheck
{
	static final long DAY = 86400000L;
	static final Date T0 = new Date(1_700_000_000_000L);
	static int failures = 0;

	public static void main(String[] args)
	{
		// grades
		ok("grade wrong -> Again", Forgetting.grade(att(false, "confident", 0, 0)) == Forgetting.AGAIN, "");
		ok("grade correct hint 2 -> Again", Forgetting.grade(att(true, "confident", 2, 0)) == Forgetting.AGAIN, "");
		ok("grade correct notsure -> Hard", Forgetting.grade(att(true, "notsure", 0, 0)) == Forgetting.HARD, "");
		ok("grade correct noidea -> Hard", Forgetting.grade(att(true, "noidea", 0, 0)) == Forgetting.HARD, "");
		ok("grade correct confident hint 1 -> Hard", Forgetting.grade(att(true, "confident", 1, 0)) == Forgetting.HARD, "");
		ok("grade correct mostlysure hint 0 -> Good", Forgetting.grade(att(true, "mostlysure", 0, 0)) == Forgetting.GOOD, "");
		ok("grade correct confident hint 0 -> Good", Forgetting.grade(att(true, "confident", 0, 0)) == Forgetting.GOOD, "");
		ok("grade correct legacy null confidence -> Good", Forgetting.grade(att(true, null, 0, 0)) == Forgetting.GOOD, "");

		// curveReference
		double r1 = Forgetting.recallAfter(2.3065, 1, 1);
		double r14 = Forgetting.recallAfter(2.3065, 14, 1);
		ok("curve S=2.3065 t=1 ~ 0.947", Math.abs(r1 - 0.947) < 0.005, "" + r1);
		ok("curve S=2.3065 t=14 ~ 0.742", Math.abs(r14 - 0.742) < 0.005, "" + r14);
		boolean ninety = true;
		for (double s : new double[] { 1, 10, 100 })
		{
			ninety &= Math.abs(Forgetting.recallAfter(s, s, 1) - 0.9) < 1e-9;
		}
		ok("curve R(S,S) = 0.9", ninety, "");

		// firstGoodS
		Forgetting.State one = Forgetting.replay(list(good(0)), "competent");
		ok("first Good: S = W[2]", one != null && one.s == Forgetting.W[2] && one.reviews == 1 && one.lapses == 0, one == null ? "null" : "" + one.s);

		// difficultyOffset
		double dc = Forgetting.replay(list(good(0)), "competent").d;
		double de = Forgetting.replay(list(good(0)), "expert").d;
		double db = Forgetting.replay(list(good(0)), "beginner").d;
		ok("difficulty offset +1 expert / -1 beginner", Math.abs(de - (dc + 1)) < 1e-12 && Math.abs(db - (dc - 1)) < 1e-12 && db >= 1 && de <= 10, db + " " + dc + " " + de);

		// spacedGrowth
		double s1 = one.s;
		double s3 = Forgetting.replay(list(good(0), good(3)), "competent").s;
		double s10 = Forgetting.replay(list(good(0), good(10)), "competent").s;
		ok("spaced growth day 3 > single", s3 > s1, s3 + " vs " + s1);
		ok("spaced growth day 10 > day 3", s10 > s3, s10 + " vs " + s3);

		// lapseKeepsLow
		Forgetting.State lap = Forgetting.replay(list(good(0), wrong(3), good(4)), "competent");
		ok("lapse keeps S low", lap.s < Forgetting.W[2] * 2 && lap.lapses == 1 && lap.reviews == 3, "" + lap.s);

		// sameDay: py-fsrs clamps the Good/Hard same-day increase at >= 1 (S never shrinks); spec check adapted, see report
		List<Attempt> two = list(good(0), good(0));
		two.get(1).at = new Date(T0.getTime() + 10 * 60000L);
		double ss = Forgetting.replay(two, "competent").s;
		ok("same day Good: S not below single, below spaced", ss >= s1 && ss < s3, ss + " vs " + s1 + " / " + s3);
		List<Attempt> sdAgain = list(good(0), wrong(0));
		sdAgain.get(1).at = new Date(T0.getTime() + 10 * 60000L);
		double sa = Forgetting.replay(sdAgain, "competent").s;
		ok("same day Again: S shrinks (same-day formula, not lapse)", sa < s1 && sa > 0, "" + sa);

		// py-fsrs 6.3.4 _short_term_stability floors Hard, Good and Easy at 1 (only Again can shrink S same-day)
		List<Attempt> sdHard = list(good(0), att(true, "notsure", 0, 0));
		sdHard.get(1).at = new Date(T0.getTime() + 10 * 60000L);
		double sh = Forgetting.replay(sdHard, "competent").s;
		ok("same day Hard: floored at 1 like py-fsrs, S == single Good", sh == s1, sh + " vs " + s1);

		// noDateSkipped
		Attempt nd = good(0);
		nd.at = null;
		ok("no-date attempts skipped", Forgetting.replay(list(nd), "competent") == null && Forgetting.recall(null, T0, 1) == 1.0, "");

		// futureClamped
		Forgetting.State fut = Forgetting.replay(list(good(0)), "competent");
		Date before = new Date(T0.getTime() - 2 * 3600000L);
		ok("future clamped recall 1.0", Forgetting.recall(fut, before, 1) == 1.0, "" + Forgetting.recall(fut, before, 1));

		// kFaster
		Date now = new Date(T0.getTime() + 5 * DAY);
		double r05 = Forgetting.recall(fut, now, 0.5), rk1 = Forgetting.recall(fut, now, 1), rk2 = Forgetting.recall(fut, now, 2);
		ok("k faster forgets sooner", rk2 < rk1 && rk1 < r05, rk2 + " " + rk1 + " " + r05);

		// determinism and ordering independence of unsorted nulls
		ok("deterministic", Forgetting.replay(list(good(0), good(3)), "competent").s == s3, "");

		// personal forgetting speed k (spec section 2)
		Map<String, String> topics = new HashMap<>(), diffs = new HashMap<>();
		List<Attempt> none = list(on("a", good(0)), on("a", good(0.5)), on("a", wrong(0.9)));
		topics.put("a", "t1");
		Forgetting.Speeds sNone = Forgetting.speeds(none, topics, diffs);
		ok("noGapReviewsK1", sNone.learner == 1 && sNone.of("t1") == 1, sNone.learner + " " + sNone.of("t1"));

		double s0 = Forgetting.W[2]; // first Good: reviewing at t = S gives R0 = 0.9
		List<Attempt> misses6 = new ArrayList<>();
		topics = new HashMap<>();
		for (int i = 0; i < 6; i++)
		{
			topics.put("m" + i, "t1");
			misses6.add(on("m" + i, good(0)));
			misses6.add(on("m" + i, wrong(s0)));
		}
		double km = Forgetting.speeds(misses6, topics, diffs).learner;
		ok("missesRaiseK", km > 1 && km <= 2 && Math.abs(km - 11 / 5.6) < 1e-3, "" + km);

		List<Attempt> hits6 = new ArrayList<>();
		for (int i = 0; i < 6; i++)
		{
			hits6.add(on("m" + i, good(0)));
			hits6.add(on("m" + i, good(14)));
		}
		double kh = Forgetting.speeds(hits6, topics, diffs).learner;
		ok("hitsLowerK", kh < 1 && kh >= 0.5, "" + kh);

		topics = new HashMap<>();
		topics.put("a", "t1");
		topics.put("b", "t1");
		List<Attempt> two2 = list(on("a", good(0)), on("a", wrong(s0)), on("b", good(0)), on("b", wrong(s0)));
		double r0 = Forgetting.recall(Forgetting.replay(list(good(0)), "competent"), new Date(T0.getTime() + (long) (s0 * DAY)), 1);
		double ksh = Forgetting.speeds(two2, topics, diffs).learner;
		ok("shrinkage: (5+2)/(5+sum(1-R0))", Math.abs(r0 - 0.9) < 1e-6 && Math.abs(ksh - 7 / (5 + 2 * (1 - r0))) < 1e-9 && Math.abs(ksh - 1.346) < 1e-3, ksh + " r0 " + r0);

		topics = new HashMap<>();
		List<Attempt> pool = new ArrayList<>();
		for (int i = 0; i < 3; i++)
		{
			topics.put("x" + i, "t2");
			topics.put("y" + i, "t3");
			pool.add(on("x" + i, good(0)));
			pool.add(on("x" + i, wrong(s0)));
			pool.add(on("y" + i, good(0)));
			pool.add(on("y" + i, good(14)));
		}
		topics.put("z", "t1");
		pool.add(on("z", good(0)));
		Forgetting.Speeds sp = Forgetting.speeds(pool, topics, diffs);
		ok("topicPoolsToLearner: no gap reviews -> learner", sp.of("t1") == sp.learner && sp.of("nope") == sp.learner, sp.of("t1") + " " + sp.learner);
		ok("topicPoolsToLearner: misses only -> above learner", sp.of("t2") > sp.learner && sp.of("t3") < sp.learner && sp.of("t2") <= 2 && sp.of("t3") >= 0.5, sp.of("t2") + " " + sp.of("t3") + " " + sp.learner);
		List<Attempt> rev = new ArrayList<>(pool);
		Collections.reverse(rev);
		ok("any input order, caller list untouched", Forgetting.speeds(rev, topics, diffs).learner == sp.learner && rev.get(0) == pool.get(pool.size() - 1), "");

		topics = new HashMap<>();
		topics.put("a", "t1");
		double kb = Forgetting.speeds(list(on("a", good(0)), on("a", wrong(s0))), topics, diffs).learner;
		ok("oneBadDay: one miss < 1.2", kb > 1 && kb < 1.2, "" + kb);

		double ku = Forgetting.speeds(list(on("q9", good(0)), on("q9", wrong(s0)), on("a", good(0)), on("a", good(0.5))), topics, diffs).learner;
		ok("unknownQuestionIgnored", ku == 1, "" + ku);

		// freshness (competentmin 60, expertmin 85, margin 5)
		ok("freshness competent pt 56 -> al_dia", "al_dia".equals(Forgetting.freshness(56, "competent", null, 60, 85, 5)), "");
		ok("freshness competent pt 54 -> conviene_repasar", "conviene_repasar".equals(Forgetting.freshness(54, "competent", null, 60, 85, 5)), "");
		ok("freshness competent required competent pt 54 -> necesita_repaso", "necesita_repaso".equals(Forgetting.freshness(54, "competent", "competent", 60, 85, 5)), "");
		ok("freshness expert required competent pt 82 -> al_dia", "al_dia".equals(Forgetting.freshness(82, "expert", "competent", 60, 85, 5)), "");
		ok("freshness expert required competent pt 78 -> conviene_repasar", "conviene_repasar".equals(Forgetting.freshness(78, "expert", "competent", 60, 85, 5)), "");
		ok("freshness band null -> null", Forgetting.freshness(0, null, "competent", 60, 85, 5) == null, "");
		ok("noRequiredNoNecesita", "conviene_repasar".equals(Forgetting.freshness(10, "competent", null, 60, 85, 5)), "");
		ok("belowRequiredOutOfScope", !"necesita_repaso".equals(Forgetting.freshness(20, "beginner", "competent", 60, 85, 5)), "");

		// settings
		Forgetting.Settings bad = Forgetting.settings(id -> "abc");
		ok("settingsFallback: all defaults + reasons", bad.margin == 5 && bad.graceDays == 2 && bad.preshiftHour == 18 && bad.target == 0.85 && "noshow".equals(bad.alerts)
			&& "required".equals(bad.scope) && "email".equals(bad.notify) && bad.preshift && !bad.reasons.isEmpty(), bad.reasons);
		ok("settings: notify bogus -> email with a reason", "email".equals(Forgetting.settings(id -> "testu_readiness_notify".equals(id) ? "bogus" : null).notify)
			&& Forgetting.settings(id -> "testu_readiness_notify".equals(id) ? "bogus" : null).reasons.contains("testu_readiness_notify_invalid"), "");
		ok("settings: notify blank -> email; console -> console; email -> email", "email".equals(Forgetting.settings(id -> null).notify)
			&& "console".equals(Forgetting.settings(id -> "testu_readiness_notify".equals(id) ? "console" : null).notify)
			&& "email".equals(Forgetting.settings(id -> "testu_readiness_notify".equals(id) ? "email" : null).notify), "");
		Forgetting.Settings blank = Forgetting.settings(id -> null);
		ok("settings blank -> defaults, no reasons", blank.margin == 5 && blank.reasons.isEmpty() && Forgetting.settings(id -> "  ").reasons.isEmpty(), blank.reasons);
		Map<String, String> cfg = new HashMap<>();
		cfg.put("testu_retention_target", "1.5");
		cfg.put("testu_readiness_alerts", "maybe");
		cfg.put("testu_freshness_margin", "7");
		cfg.put("testu_preshift_nudge", "off");
		cfg.put("testu_readiness_scope", "critical");
		cfg.put("testu_readiness_graceday", "15");
		Forgetting.Settings s7 = Forgetting.settings(cfg::get);
		ok("settings: target 1.5 -> 0.85, alerts maybe -> noshow, margin 7, nudge off, scope critical, grace 15 -> 2",
			s7.target == 0.85 && "noshow".equals(s7.alerts) && s7.margin == 7 && !s7.preshift && "critical".equals(s7.scope) && s7.graceDays == 2 && s7.reasons.size() == 3, s7.reasons);
		cfg.put("testu_readiness_graceday", "14");
		cfg.put("testu_retention_target", "0.9");
		cfg.put("testu_preshift_nudge", "false");
		Forgetting.Settings s8 = Forgetting.settings(cfg::get);
		ok("settings: grace 14, target 0.9, nudge false", s8.graceDays == 14 && s8.target == 0.9 && !s8.preshift, "");

		// preshift hour: 8-19 only (quiet hours), anything else -> default 18 with a reason
		for (String h : new String[] {"7", "20", "0", "23"})
		{
			Forgetting.Settings ph = Forgetting.settings(id -> "testu_preshift_hour".equals(id) ? h : null);
			ok("preshift hour " + h + " -> 18 + reason", ph.preshiftHour == 18 && ph.reasons.contains("testu_preshift_hour_invalid"), ph.reasons);
		}
		for (int h : new int[] {8, 19})
		{
			Forgetting.Settings ph = Forgetting.settings(id -> "testu_preshift_hour".equals(id) ? "" + h : null);
			ok("preshift hour " + h + " ok", ph.preshiftHour == h && ph.reasons.isEmpty(), ph.reasons);
		}

		// unitsWithoutManager: distinct enabled teams in the action rows with no manager; unknown/missing ids are skipped
		Map<String, org.openedit.Data> teams = new HashMap<>();
		teams.put("t1", team("t1", "Uno", "u1", "true"));
		teams.put("t2", team("t2", "Dos", null, "true"));
		teams.put("t3", team("t3", "Tres", "", null));
		teams.put("t4", team("t4", "Cuatro", null, "false"));
		ok("unitsWithoutManager: t2,t3 counted once each; t1 has manager, t4 disabled, ghost/null/blank skipped",
			Forgetting.unitsWithoutManager(java.util.Arrays.asList("t1", "t2", "t2", "t3", "t4", "ghost", null, ""), teams) == 2, "");
		ok("unitsWithoutManager: nothing -> 0", Forgetting.unitsWithoutManager(new ArrayList<String>(), teams) == 0 && Forgetting.unitsWithoutManager(java.util.Arrays.asList("t2"), null) == 0, "");

		// returnDay (today 2026-11-26, mindays 5)
		StreakCalc.In ri = rin("2026-11-05", "2026-11-06", "2026-11-07", "2026-11-08", "2026-11-09", "2026-11-10", "2026-11-11", "2026-11-19", "2026-11-20", "2026-11-21", "2026-11-22", "2026-11-23", "2026-11-24", "2026-11-25");
		StreakCalc.Shift shf = new StreakCalc.Shift();
		shf.validfrom = LocalDate.parse("2026-11-01");
		shf.anchor = LocalDate.parse("2026-11-12");
		shf.on = 7;
		shf.off = 7;
		ri.shifts.add(shf);
		ok("returnAfterShift", LocalDate.parse("2026-11-19").equals(rday(ri, 5)), rday(ri, 5));
		StreakCalc.In rm = rin("2026-11-09", "2026-11-10", "2026-11-11", "2026-11-12", "2026-11-13", "2026-11-23");
		ok("returnFromMissedOnly (later short block ignored)", LocalDate.parse("2026-11-23").equals(rday(rm, 5)), rday(rm, 5));
		StreakCalc.In rs = rin("2026-11-09", "2026-11-10", "2026-11-11", "2026-11-12", "2026-11-13");
		ok("stillAway: missed block to yesterday, nothing done today -> null", rday(rs, 5) == null, rday(rs, 5));
		rs.done.add(LocalDate.parse("2026-11-26"));
		ok("missed block to yesterday, done today -> today", LocalDate.parse("2026-11-26").equals(rday(rs, 5)), rday(rs, 5));
		StreakCalc.In rq = rin("2026-11-09", "2026-11-10", "2026-11-11", "2026-11-12", "2026-11-13");
		StreakCalc.Pause pq = new StreakCalc.Pause();
		pq.id = "q";
		pq.from = LocalDate.parse("2026-11-16");
		pq.to = LocalDate.parse("2026-11-30");
		rq.pauses.add(pq);
		ok("stillAway: today still paused -> null", rday(rq, 5) == null, rday(rq, 5));
		StreakCalc.In ry = rin("2026-11-04", "2026-11-05", "2026-11-06", "2026-11-07", "2026-11-08", "2026-11-09", "2026-11-10");
		ry.shifts.add(shift("2026-11-01", "2026-11-11", 14, 14)); // off 11-11..11-24, on from 11-25
		ok("shift resumed yesterday, no activity -> yesterday", LocalDate.parse("2026-11-25").equals(rday(ry, 5)), rday(ry, 5));
		StreakCalc.In rg = rin("2026-11-09", "2026-11-10", "2026-11-11", "2026-11-12", "2026-11-13", "2026-11-20", "2026-11-23", "2026-11-24", "2026-11-25");
		ok("shortGapNoReturn", rday(rg, 5) == null, rday(rg, 5));
		StreakCalc.In rp = rin("2026-11-09", "2026-11-10", "2026-11-11", "2026-11-18", "2026-11-19", "2026-11-20", "2026-11-23", "2026-11-24", "2026-11-25");
		StreakCalc.Pause pz = new StreakCalc.Pause();
		pz.id = "p";
		pz.from = LocalDate.parse("2026-11-12");
		pz.to = LocalDate.parse("2026-11-17"); // Thu..Tue over an org-rest weekend: 4 counted days
		rp.pauses.add(pz);
		ok("pauseOverWeekend: 4 counted days < 5 -> no return", rday(rp, 5) == null && rday(rp, 4) != null, rday(rp, 5));
		rp.done.clear();
		rp.done.addAll(rin("2026-11-09", "2026-11-10", "2026-11-11").done);
		rp.today = LocalDate.parse("2026-11-18");
		StreakCalc.Out po = StreakCalc.compute(rp);
		ok("pauseOverWeekend: counted days == daysAway, expected-back day = today",
			po.daysAway == 4 && LocalDate.parse("2026-11-18").equals(rday(rp, po.daysAway)) && rday(rp, po.daysAway + 1) == null, po.daysAway);
		ok("noDoneNoReturn", rday(rin(), 5) == null, rday(rin(), 5));
		// catch-up done on the last rest day (shift off 11-11..11-24, catch-up 11-24, back 11-25): awayStart is before it
		StreakCalc.In rc = rin("2026-11-04", "2026-11-05", "2026-11-06", "2026-11-07", "2026-11-08", "2026-11-09", "2026-11-10", "2026-11-24");
		rc.shifts.add(shift("2026-11-01", "2026-11-11", 14, 14));
		StreakCalc.Out rco = StreakCalc.compute(rc);
		LocalDate rcs = Forgetting.awayStart(rco, rc, 5);
		ok("catch-up on last rest day: return 11-25, awayStart <= 11-24",
			LocalDate.parse("2026-11-25").equals(rday(rc, 5)) && rcs != null && !rcs.isAfter(LocalDate.parse("2026-11-24")), rday(rc, 5) + " " + rcs);
		ok("awayStart null when not back", Forgetting.awayStart(StreakCalc.compute(rq), rq, 5) == null, "");

		// returnDay + upkeep end to end: 14x14, off 11-10..11-23, on from 11-24, nothing done since (today 11-26, grace 2)
		StreakCalc.In ee = rin("2026-11-03", "2026-11-04", "2026-11-05", "2026-11-06", "2026-11-07", "2026-11-08", "2026-11-09");
		ee.shifts.add(shift("2026-11-01", "2026-11-10", 14, 14));
		LocalDate eret = rday(ee, 5);
		Map<String, Object> est = new HashMap<>();
		est.put("freshness", "conviene_repasar"); est.put("band", "competent"); est.put("requiredlevel", "competent");
		LearningEngine.Learner nobody = LearningEngine.learner("u", List.of());
		String[] eu = Forgetting.upkeep(Forgetting.facts(est, List.of("q1"), nobody, null, false), eret, ee.today, Forgetting.shiftStartsTomorrow(ee), set("noshow", "required"));
		ok("e2e no-show after shift -> action b", LocalDate.parse("2026-11-24").equals(eret) && "action".equals(eu[0]) && "b".equals(eu[1]), eret + " " + java.util.Arrays.toString(eu));
		eu = Forgetting.upkeep(Forgetting.facts(est, List.of("q1"), nobody, null, true), eret, ee.today, Forgetting.shiftStartsTomorrow(ee), set("noshow", "required"));
		ok("e2e catch-up finished -> not b", !"b".equals(eu[1]), java.util.Arrays.toString(eu));

		// rule (d): shift starts tomorrow (office learner, Sat/Sun org rest; 2026-11-22 is a Sunday)
		Forgetting.TopicFacts fn = tf("necesita_repaso", "competent", "competent", false);
		StreakCalc.In mon = rin();
		mon.today = LocalDate.parse("2026-11-23");
		ok("d: Mon -> Tue workdays -> no d", !Forgetting.shiftStartsTomorrow(mon) && !"d".equals(Forgetting.upkeep(fn, null, mon.today, Forgetting.shiftStartsTomorrow(mon), set("all", "required"))[1]), "");
		StreakCalc.In sun = rin();
		sun.today = LocalDate.parse("2026-11-22");
		ok("d: Sun (org rest) -> Mon workday -> d", Forgetting.shiftStartsTomorrow(sun) && "d".equals(Forgetting.upkeep(fn, null, sun.today, Forgetting.shiftStartsTomorrow(sun), set("all", "required"))[1]), "");

		// upkeep (today 2026-11-26, return 2026-11-23, grace 2)
		LocalDate today = LocalDate.parse("2026-11-26"), ret = LocalDate.parse("2026-11-23");
		ok("upkeepOk", up(tf("al_dia", "competent", "competent", false), null, today, false, "noshow", "required", "ok", null), "");
		ok("upkeepReview", up(tf("necesita_repaso", "competent", "competent", false), null, today, false, "noshow", "required", "review", "freshness"), "");
		Forgetting.TopicFacts fa = tf("conviene_repasar", "beginner", "competent", false);
		fa.wrongSinceReturn = true;
		ok("actionA", up(fa, ret, today, false, "confirmed", "required", "action", "a"), "");
		ok("below required, no wrong answer: out of scope", Forgetting.upkeep(tf("conviene_repasar", "beginner", "competent", false), ret, today, false, set("all", "required")) == null, "");
		ok("below required, alerts off: null", Forgetting.upkeep(fa, ret, today, false, set("off", "required")) == null, "");
		Forgetting.TopicFacts fb = tf("conviene_repasar", "competent", "competent", false);
		ok("actionB noshow", up(fb, ret, today, false, "noshow", "required", "action", "b"), "");
		ok("actionB not with confirmed", !"b".equals(Forgetting.upkeep(fb, ret, today, false, set("confirmed", "required"))[1]), "");
		ok("actionB not inside grace", !"b".equals(Forgetting.upkeep(fb, ret, ret.plusDays(1), false, set("noshow", "required"))[1]), "");
		ok("actionB at exactly grace", up(fb, ret, ret.plusDays(2), false, "noshow", "required", "action", "b"), "");
		fb.catchupFinished = true;
		ok("reviewDone: catchup finished clears b", !"b".equals(Forgetting.upkeep(fb, ret, today, false, set("noshow", "required"))[1]), "");
		ok("reviewDone: al_dia clears b", !"b".equals(Forgetting.upkeep(tf("al_dia", "competent", "competent", false), ret, today, false, set("noshow", "required"))[1]), "");
		Forgetting.TopicFacts fc = tf("al_dia", "competent", "competent", true);
		fc.unresolvedHciSinceReturn = true;
		ok("actionC critical", up(fc, ret, today, false, "confirmed", "required", "action", "c"), "");
		fc.critical = false;
		ok("actionC not critical", !"c".equals(Forgetting.upkeep(fc, ret, today, false, set("all", "required"))[1]), "");
		Forgetting.TopicFacts fd = tf("necesita_repaso", "competent", "competent", false);
		ok("actionD with all", up(fd, null, today, true, "all", "required", "action", "d"), "");
		ok("actionD only when all", up(fd, null, today, true, "noshow", "required", "review", "freshness"), "");
		fd.catchupFinished = true;
		ok("actionD not when review done", up(fd, null, today, true, "all", "required", "review", "freshness"), "");
		Forgetting.TopicFacts fp = tf("necesita_repaso", "competent", "competent", true);
		fp.unresolvedHciSinceReturn = true;
		fp.wrongSinceReturn = true;
		ok("precedence c over b/d", up(fp, ret, today, true, "all", "required", "action", "c"), "");
		fp.band = "beginner";
		ok("precedence a over c", up(fp, ret, today, true, "all", "required", "action", "a"), "");
		ok("alertsOff never action", "review".equals(Forgetting.upkeep(fc2(), ret, today, true, set("off", "required"))[0]), "");
		ok("scopeCritical non-critical -> null", Forgetting.upkeep(tf("al_dia", "competent", "competent", false), null, today, false, set("noshow", "critical")) == null, "");
		ok("scopeCritical critical -> ok", up(tf("al_dia", "competent", "competent", true), null, today, false, "noshow", "critical", "ok", null), "");
		Forgetting.TopicFacts fcb = tf("conviene_repasar", "beginner", "competent", true);
		fcb.unresolvedHciSinceReturn = true;
		ok("cBelowRequired", up(fcb, ret, today, false, "confirmed", "required", "action", "c"), "");
		ok("cBelowRequired, alerts off -> null", Forgetting.upkeep(fcb, ret, today, false, set("off", "required")) == null, "");
		ok("noRequiredNoUpkeep", Forgetting.upkeep(tf("al_dia", "competent", null, true), null, today, false, set("all", "required")) == null, "");
		ok("null freshness (never answered) clears b", !"b".equals(Forgetting.upkeep(tf(null, "competent", "competent", false), ret, today, false, set("noshow", "required"))[1]), "");

		// facts from answers (return start = T0 + 10 days, the return day's org-local start)
		Date start = new Date(T0.getTime() + 10 * DAY);
		Map<String, Object> st = new HashMap<>();
		st.put("freshness", "al_dia"); st.put("band", "competent"); st.put("requiredlevel", "competent"); st.put("critical", Boolean.TRUE);
		List<String> topicQs = List.of("q1", "q2");
		Attempt wrongAt = on("q1", att(false, "notsure", 0, 10));
		Attempt wrongBefore = on("q1", att(false, "notsure", 0, 10));
		wrongBefore.at = new Date(start.getTime() - 1);
		Attempt hci = on("q2", att(false, "confident", 0, 5));
		Attempt hciAgain = on("q2", att(true, "notsure", 0, 11)); // correct but unsure: still unresolved
		Attempt other = on("q9", att(false, "confident", 0, 12)); // not a topic question
		Forgetting.TopicFacts ff = Forgetting.facts(st, topicQs, LearningEngine.learner("u", List.of(wrongAt)), start, false);
		ok("facts: wrong exactly at the return start counts", ff.wrongSinceReturn && ff.critical && "competent".equals(ff.required), "");
		ok("facts: wrong 1 ms before the return start does not", !Forgetting.facts(st, topicQs, LearningEngine.learner("u", List.of(wrongBefore)), start, false).wrongSinceReturn, "");
		ok("facts: no return -> false", !Forgetting.facts(st, topicQs, LearningEngine.learner("u", List.of(wrongAt)), null, false).wrongSinceReturn, "");
		ok("facts: other topic's wrong ignored", !Forgetting.facts(st, topicQs, LearningEngine.learner("u", List.of(other)), start, false).wrongSinceReturn, "");
		ff = Forgetting.facts(st, topicQs, LearningEngine.learner("u", List.of(hci, hciAgain)), start, true);
		ok("facts: unresolved HCI answered since return", ff.unresolvedHciSinceReturn && !ff.wrongSinceReturn && ff.catchupFinished, "");
		ok("facts: unresolved HCI not answered since return", !Forgetting.facts(st, topicQs, LearningEngine.learner("u", List.of(hci)), start, false).unresolvedHciSinceReturn, "");

		if (failures > 0)
		{
			System.out.println("ForgettingCheck: " + failures + " FAILED");
			System.exit(1);
		}
		System.out.println("ForgettingCheck: all ok");
	}

	static StreakCalc.In rin(String... done)
	{
		StreakCalc.In in = new StreakCalc.In();
		in.today = LocalDate.parse("2026-11-26");
		in.orgRest = EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY);
		for (String d : done)
		{
			in.done.add(LocalDate.parse(d));
		}
		return in;
	}

	static StreakCalc.Shift shift(String validfrom, String anchor, int on, int off)
	{
		StreakCalc.Shift s = new StreakCalc.Shift();
		s.validfrom = LocalDate.parse(validfrom);
		s.anchor = LocalDate.parse(anchor);
		s.on = on;
		s.off = off;
		return s;
	}

	static LocalDate rday(StreakCalc.In in, int min)
	{
		return Forgetting.returnDay(StreakCalc.compute(in), in, min);
	}

	static Forgetting.TopicFacts tf(String freshness, String band, String required, boolean critical)
	{
		Forgetting.TopicFacts f = new Forgetting.TopicFacts();
		f.freshness = freshness;
		f.band = band;
		f.required = required;
		f.critical = critical;
		return f;
	}

	static Forgetting.TopicFacts fc2()
	{
		Forgetting.TopicFacts f = tf("necesita_repaso", "competent", "competent", true);
		f.unresolvedHciSinceReturn = true;
		return f;
	}

	static Forgetting.Settings set(String alerts, String scope)
	{
		Forgetting.Settings s = new Forgetting.Settings();
		s.alerts = alerts;
		s.scope = scope;
		return s;
	}

	static boolean up(Forgetting.TopicFacts f, LocalDate ret, LocalDate today, boolean tomorrow, String alerts, String scope, String upkeep, String reason)
	{
		String[] r = Forgetting.upkeep(f, ret, today, tomorrow, set(alerts, scope));
		return r != null && upkeep.equals(r[0]) && (reason == null ? r[1] == null : reason.equals(r[1]));
	}

	static Attempt att(boolean correct, String confidence, int hint, double days)
	{
		Attempt a = new Attempt();
		a.questionid = "q1";
		a.mode = "learn";
		a.correct = correct;
		a.confidence = confidence;
		a.hintlevel = hint;
		a.at = new Date(T0.getTime() + (long) (days * DAY));
		return a;
	}

	static Attempt on(String question, Attempt a)
	{
		a.questionid = question;
		return a;
	}

	static Attempt good(double days)
	{
		return att(true, "confident", 0, days);
	}

	static Attempt wrong(double days)
	{
		return att(false, "confident", 0, days);
	}

	static List<Attempt> list(Attempt... in)
	{
		List<Attempt> out = new ArrayList<>();
		for (Attempt a : in)
		{
			out.add(a);
		}
		return out;
	}

	static org.openedit.Data team(String id, String name, String manager, String enabled)
	{
		org.openedit.data.BaseData d = new org.openedit.data.BaseData();
		d.setId(id);
		d.setName(name);
		if (manager != null)
			d.setValue("manager", manager);
		if (enabled != null)
			d.setValue("enabled", enabled);
		return d;
	}

	static void ok(String name, boolean pass, Object detail)
	{
		if (!pass)
		{
			failures++;
		}
		System.out.println((pass ? "ok   " : "FAIL ") + name + (pass ? "" : "  -> " + detail));
	}
}
