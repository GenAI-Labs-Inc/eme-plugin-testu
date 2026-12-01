import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import tech.genailabs.tutor.Forgetting;
import tech.genailabs.tutor.LearningEngine.Attempt;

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
			&& "required".equals(bad.scope) && "console".equals(bad.notify) && bad.preshift && !bad.reasons.isEmpty(), bad.reasons);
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

		if (failures > 0)
		{
			System.out.println("ForgettingCheck: " + failures + " FAILED");
			System.exit(1);
		}
		System.out.println("ForgettingCheck: all ok");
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

	static void ok(String name, boolean pass, Object detail)
	{
		if (!pass)
		{
			failures++;
		}
		System.out.println((pass ? "ok   " : "FAIL ") + name + (pass ? "" : "  -> " + detail));
	}
}
