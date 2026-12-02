package tech.genailabs.tutor;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import tech.genailabs.tutor.LearningEngine.Attempt;

/**
 * Pure FSRS-6 memory replay and recall for one learner x question (spec 2026-11-30-forgetting-model-design, section 1).
 * No server, no I/O. Replay is deterministic: same attempts + same now + same k give the same output.
 *
 * Ported from the open-spaced-repetition py-fsrs reference, fsrs/scheduler.py, py-fsrs 6.3.4 (main at cb8b14e5, 2026-11-29).
 * Differences from the task brief, where py-fsrs wins:
 * - lapse stability is capped at S / e^(W17*W18) (py-fsrs), not at S;
 * - same-day Hard/Good stability growth is floored at 1 (py-fsrs), so a same-day repeat never shrinks S; Again is not floored;
 * - stability floor 0.001 (STABILITY_MIN).
 * Differences from py-fsrs by design: elapsed time is fractional days (py-fsrs floors to whole days), and the initial
 * difficulty carries a question-difficulty offset (spec). Parameters are never fitted in v1.
 */
public final class Forgetting
{
	/** FSRS-6 default parameters (w0..w20). */
	public static final double[] W = { 0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666, 0.796, 1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542 };

	public static final int AGAIN = 1, HARD = 2, GOOD = 3; // never Easy

	/** Default retention target (testu_retention_target). */
	public static final double DEFAULT_TARGET = 0.85;

	public static final double K_PRIOR = 5, K_MIN = 0.5, K_MAX = 2;

	static final double STABILITY_MIN = 0.001;
	static final long DAY_MS = 86400000L;
	static final double FACTOR = Math.pow(0.9, -1.0 / W[20]) - 1;

	private Forgetting()
	{
	}

	/** Memory of one question: stability (days to 90% recall), difficulty 1-10, last review, counts. */
	public static final class State
	{
		public double s, d;
		public Date last;
		public int reviews, lapses;
	}

	/** FSRS grade of an answer: wrong or hint >= 2 -> Again; notsure / noidea / hint 1 -> Hard; otherwise Good. */
	public static int grade(Attempt a)
	{
		if (!a.correct || a.hintlevel >= 2)
		{
			return AGAIN;
		}
		if (a.hintlevel == 1 || "notsure".equals(a.confidence) || "noidea".equals(a.confidence))
		{
			return HARD;
		}
		return GOOD;
	}

	/**
	 * Replays the attempts (oldest first, all modes) of one question at k = 1; attempts without a date are skipped.
	 * inDifficulty is LearningEngine's "beginner" | "competent" | "expert". Null when no dated attempt.
	 */
	public static State replay(List<Attempt> inOldestFirst, String inDifficulty)
	{
		int offset = "expert".equals(inDifficulty) ? 1 : "beginner".equals(inDifficulty) ? -1 : 0;
		State st = null;
		for (Attempt a : inOldestFirst)
		{
			if (a.at == null)
			{
				continue;
			}
			int g = grade(a);
			if (st == null)
			{
				st = new State();
				st.s = Math.max(W[g - 1], STABILITY_MIN);
				st.d = clampD(initialD(g) + offset);
				st.reviews = 1;
			}
			else
			{
				double days = Math.max(0, (a.at.getTime() - st.last.getTime()) / (double) DAY_MS);
				double s;
				if (days < 1.0)
				{
					s = shortTerm(st.s, g);
				}
				else
				{
					double r = recallAfter(st.s, days, 1);
					s = g == AGAIN ? forget(st.d, st.s, r) : recalled(st.d, st.s, r, g);
				}
				st.d = nextD(st.d, g);
				st.s = Math.max(s, STABILITY_MIN);
				st.reviews++;
				if (g == AGAIN)
				{
					st.lapses++;
				}
			}
			st.last = a.at;
		}
		return st;
	}

	/** Recall now with personal forgetting speed k; 1.0 when never answered; time before the last review counts as 0. */
	public static double recall(State st, Date inNow, double k)
	{
		if (st == null)
		{
			return 1.0;
		}
		return recallAfter(st.s, (inNow.getTime() - st.last.getTime()) / (double) DAY_MS, k);
	}

	/** R = (1 + F * k * days / s)^(-w20); days clamped at 0. */
	public static double recallAfter(double s, double days, double k)
	{
		return Math.pow(1 + FACTOR * k * Math.max(0, days) / s, -W[20]);
	}

	/** Personal forgetting speed: learner overall and per topic (topics without gap reviews are absent and fall back to the learner). */
	public static final class Speeds
	{
		public double learner = 1;
		public Map<String, Double> byTopic = new HashMap<>();

		public double of(String inTopicid)
		{
			Double k = byTopic.get(inTopicid);
			return k == null ? learner : k;
		}
	}

	/**
	 * Spec section 2. A gap review is an answer >= 1 day after the previous dated answer to the same question; R0 is the
	 * k = 1 recall of the state replayed from that question's earlier answers, a miss is grade Again.
	 * k_L = (5 + misses) / (5 + sum(1 - R0)); k_LT = (5 * k_L + misses_T) / (5 + sum_T(1 - R0)); both clamped 0.5-2.
	 * Questions missing from inTopicOfQuestion are ignored; attempts may come in any order (a sorted copy is used).
	 * ponytail: ratio estimator; hierarchical / global re-fit is a later offline tool
	 */
	public static Speeds speeds(List<Attempt> inAll, Map<String, String> inTopicOfQuestion, Map<String, String> inDifficultyOfQuestion)
	{
		List<Attempt> sorted = new ArrayList<>();
		for (Attempt a : inAll)
		{
			if (a.at != null && inTopicOfQuestion.get(a.questionid) != null)
			{
				sorted.add(a);
			}
		}
		sorted.sort(Comparator.comparing((Attempt a) -> a.at)); // stable
		Map<String, List<Attempt>> byQuestion = new LinkedHashMap<>();
		for (Attempt a : sorted)
		{
			byQuestion.computeIfAbsent(a.questionid, q -> new ArrayList<>()).add(a);
		}
		double misses = 0, expected = 0;
		Map<String, double[]> topic = new HashMap<>(); // { misses, expected }
		for (Map.Entry<String, List<Attempt>> e : byQuestion.entrySet())
		{
			List<Attempt> list = e.getValue();
			for (int i = 1; i < list.size(); i++)
			{
				Attempt a = list.get(i);
				if ((a.at.getTime() - list.get(i - 1).at.getTime()) / (double) DAY_MS < 1.0)
				{
					continue;
				}
				double r0 = recall(replay(list.subList(0, i), inDifficultyOfQuestion.get(e.getKey())), a.at, 1);
				double miss = grade(a) == AGAIN ? 1 : 0;
				misses += miss;
				expected += 1 - r0;
				double[] t = topic.computeIfAbsent(inTopicOfQuestion.get(e.getKey()), x -> new double[2]);
				t[0] += miss;
				t[1] += 1 - r0;
			}
		}
		Speeds out = new Speeds();
		out.learner = clampK((K_PRIOR + misses) / (K_PRIOR + expected));
		for (Map.Entry<String, double[]> e : topic.entrySet())
		{
			out.byTopic.put(e.getKey(), clampK((K_PRIOR * out.learner + e.getValue()[0]) / (K_PRIOR + e.getValue()[1])));
		}
		return out;
	}

	/** Org settings of the forgetting model (catalog settings; blank = default silently, invalid = default plus a reason). */
	public static final class Settings
	{
		public int margin = 5, graceDays = 2, preshiftHour = 18;
		public double target = DEFAULT_TARGET;
		public String alerts = "noshow", scope = "required", notify = "email"; // console = the list only, email = also the supervisor digest
		public boolean preshift = true;
		public List<String> reasons = new ArrayList<>(); // e.g. "testu_retention_target_invalid"
	}

	/**
	 * How many distinct enabled teams among inTeamIds have no manager (team.manager blank). Ids that are null, blank or not in
	 * inTeams are skipped: a learner with no unit, or a unit that no longer exists, is not "a unit without a manager".
	 */
	public static int unitsWithoutManager(java.util.Collection<String> inTeamIds, Map<String, org.openedit.Data> inTeams)
	{
		if (inTeamIds == null || inTeams == null)
		{
			return 0;
		}
		java.util.Set<String> seen = new java.util.HashSet<>();
		for (String id : inTeamIds)
		{
			org.openedit.Data t = id == null || id.isEmpty() ? null : inTeams.get(id);
			if (t == null || "false".equals(String.valueOf(t.get("enabled"))))
			{
				continue;
			}
			String m = t.get("manager");
			if (m == null || m.trim().isEmpty())
			{
				seen.add(id);
			}
		}
		return seen.size();
	}

	public static Settings settings(Function<String, String> inSetting)
	{
		Settings s = new Settings();
		s.margin = intSetting(inSetting, "testu_freshness_margin", 5, 0, 20, s.reasons);
		s.graceDays = intSetting(inSetting, "testu_readiness_graceday", 2, 0, 14, s.reasons);
		s.preshiftHour = intSetting(inSetting, "testu_preshift_hour", 18, 0, 23, s.reasons);
		String t = value(inSetting, "testu_retention_target");
		if (t != null)
		{
			try
			{
				double d = Double.parseDouble(t);
				if (d >= 0.70 && d <= 0.95)
				{
					s.target = d;
				}
				else
				{
					s.reasons.add("testu_retention_target_invalid");
				}
			}
			catch (NumberFormatException e)
			{
				s.reasons.add("testu_retention_target_invalid");
			}
		}
		s.alerts = choice(inSetting, "testu_readiness_alerts", s.alerts, s.reasons, "off", "confirmed", "noshow", "all");
		s.scope = choice(inSetting, "testu_readiness_scope", s.scope, s.reasons, "required", "critical");
		s.notify = choice(inSetting, "testu_readiness_notify", s.notify, s.reasons, "console", "email");
		String p = choice(inSetting, "testu_preshift_nudge", "on", s.reasons, "on", "off", "true", "false");
		s.preshift = "on".equals(p) || "true".equals(p);
		return s;
	}

	/**
	 * The learner's return (spec section 5), one definition for rules a/b/c and display. Finds the latest away block of at least
	 * inMinDays counted days, counting as StreakCalc.daysAway: missed, protected, paused and shift-rest days count; org rest days are
	 * passed over without counting or ending the block.
	 * - Block with a paused or shift-rest day: the expected-back day, whether or not the learner did anything = the first day after the
	 *   block's last paused/shift-rest day that is neither a skip day (StreakCalc.skipKind) nor an org rest day; null when that day is
	 *   after today (not back yet).
	 * - Block of only missed (and protected) days: the first done day after the block; null when none.
	 * Null when no block qualifies.
	 */
	public static LocalDate returnDay(StreakCalc.Out o, StreakCalc.In in, int inMinDays)
	{
		return away(o, in, inMinDays)[1];
	}

	/**
	 * First day of the away block returnDay found (null when returnDay is null). A Puesta al día done during the break (dated before
	 * the return day) counts from here.
	 */
	public static LocalDate awayStart(StreakCalc.Out o, StreakCalc.In in, int inMinDays)
	{
		LocalDate[] a = away(o, in, inMinDays);
		return a[1] == null ? null : a[0];
	}

	/** {block's first day, return day} for returnDay/awayStart. */
	private static LocalDate[] away(StreakCalc.Out o, StreakCalc.In in, int inMinDays)
	{
		LocalDate first = null; // the block's earliest day
		LocalDate after = in.today; // first day after the block being walked (a done day, or today)
		LocalDate lastSkip = null; // the block's latest paused/shiftrest day
		int count = 0;
		for (LocalDate d = in.today.minusDays(1); ; d = d.minusDays(1))
		{
			String s = o.states.get(d);
			if (s == null || "done".equals(s)) // no state = before the first done day
			{
				if (count >= inMinDays)
				{
					return new LocalDate[] { first, lastSkip != null ? expectedBack(in, lastSkip) : in.done.contains(after) ? after : null };
				}
				if (s == null)
				{
					return new LocalDate[2];
				}
				count = 0;
				lastSkip = null;
				after = d;
				continue;
			}
			first = d;
			if (lastSkip == null && ("paused".equals(s) || "shiftrest".equals(s)))
			{
				lastSkip = d; // walking back: the first one met is the latest
			}
			if (!"rest".equals(s) && !StreakCalc.orgRestDay(in, d))
			{
				count++; // missed, protected, paused, shiftrest: exactly StreakCalc.daysAway's rule (a pause over an org rest day is passed over)
			}
		}
	}

	/** First day after inLastSkip that is neither a skip day nor an org rest day; null when it is after today. */
	private static LocalDate expectedBack(StreakCalc.In in, LocalDate inLastSkip)
	{
		for (LocalDate d = inLastSkip.plusDays(1); !d.isAfter(in.today); d = d.plusDays(1))
		{
			if (StreakCalc.skipKind(in, d) == null && !StreakCalc.orgRestDay(in, d))
			{
				return d;
			}
		}
		return null;
	}

	/** Rule (d)'s "shift starts tomorrow": today is a skip or org rest day and tomorrow is neither. */
	public static boolean shiftStartsTomorrow(StreakCalc.In in)
	{
		LocalDate t = in.today.plusDays(1);
		return (StreakCalc.skipKind(in, in.today) != null || StreakCalc.orgRestDay(in, in.today)) && StreakCalc.skipKind(in, t) == null && !StreakCalc.orgRestDay(in, t);
	}

	/** What the upkeep rules read about one learner x topic (the caller fills it; "since the return" flags are false without a return). */
	public static final class TopicFacts
	{
		public String freshness, band, required;
		public boolean critical, wrongSinceReturn, unresolvedHciSinceReturn, catchupFinished;
	}

	/**
	 * The facts upkeep() reads for one topic: freshness, band, requiredlevel and critical from its topicState inState; from the answers,
	 * wrongSinceReturn = an incorrect answer on one of inQuestionids at or after inReturnStart (the return day's org-local start) and
	 * unresolvedHciSinceReturn = one of them in l.unresolvedHci answered since then. Both false without a return (inReturnStart null).
	 * Answers only: tutor chats are not attempts and never feed readiness. Pure.
	 */
	public static TopicFacts facts(Map<?, ?> inState, java.util.Collection<String> inQuestionids, LearningEngine.Learner l, Date inReturnStart, boolean inCatchupFinished)
	{
		TopicFacts f = new TopicFacts();
		f.freshness = (String) inState.get("freshness");
		f.band = (String) inState.get("band");
		f.required = (String) inState.get("requiredlevel");
		f.critical = Boolean.TRUE.equals(inState.get("critical"));
		f.catchupFinished = inCatchupFinished;
		if (inReturnStart == null)
		{
			return f;
		}
		for (Attempt a : l.attempts)
		{
			if (a.at != null && !a.at.before(inReturnStart) && inQuestionids.contains(a.questionid))
			{
				f.wrongSinceReturn |= !a.correct;
				f.unresolvedHciSinceReturn |= l.unresolvedHci.contains(a.questionid);
			}
		}
		return f;
	}

	/**
	 * Upkeep of one topic (spec section 6): {upkeep, reason}, upkeep "ok" | "review" | "action", reason "a" | "b" | "c" | "d" |
	 * "freshness" | null; null (no upkeep) when the topic has no required level, is outside the scope, or the learner is below the
	 * required level without rule (a) or (c) (requiredgaps covers that). Precedence a > c > b > d > review > ok; alert levels gate the rules:
	 * confirmed a, c; noshow adds b; all adds d; off never gives action.
	 */
	public static String[] upkeep(TopicFacts f, LocalDate inReturn, LocalDate inToday, boolean inShiftStartsTomorrow, Settings s)
	{
		if (f.required == null || ("critical".equals(s.scope) && !f.critical))
		{
			return null;
		}
		int lvl = Math.max(0, java.util.Arrays.asList("off", "confirmed", "noshow", "all").indexOf(s.alerts));
		boolean below = LearningEngine.levelIndex(f.band) < LearningEngine.levelIndex(f.required);
		if (below && lvl >= 1 && f.wrongSinceReturn)
		{
			return new String[] { "action", "a" };
		}
		if (lvl >= 1 && f.critical && f.unresolvedHciSinceReturn) // safety alert: fires at any band
		{
			return new String[] { "action", "c" };
		}
		if (below)
		{
			return null; // requiredgaps covers it
		}
		// null freshness = the topic was never answered: no evidence to act on, so it counts as review done ((b) stays quiet;
		// requiredgaps shows the learner instead)
		boolean reviewDone = f.freshness == null || f.catchupFinished || "al_dia".equals(f.freshness);
		boolean necesita = "necesita_repaso".equals(f.freshness);
		if (lvl >= 2 && inReturn != null && ChronoUnit.DAYS.between(inReturn, inToday) >= s.graceDays && !reviewDone)
		{
			return new String[] { "action", "b" };
		}
		if (lvl >= 3 && necesita && inShiftStartsTomorrow && !reviewDone)
		{
			return new String[] { "action", "d" };
		}
		return necesita ? new String[] { "review", "freshness" } : new String[] { "ok", null };
	}

	private static String value(Function<String, String> inSetting, String inId)
	{
		String v = inSetting.apply(inId);
		return v == null || v.isBlank() ? null : v.trim();
	}

	private static int intSetting(Function<String, String> inSetting, String inId, int inDefault, int inMin, int inMax, List<String> inReasons)
	{
		String v = value(inSetting, inId);
		if (v == null)
		{
			return inDefault;
		}
		try
		{
			int i = Integer.parseInt(v);
			if (i >= inMin && i <= inMax)
			{
				return i;
			}
		}
		catch (NumberFormatException e)
		{
			// falls through to the reason
		}
		inReasons.add(inId + "_invalid");
		return inDefault;
	}

	private static String choice(Function<String, String> inSetting, String inId, String inDefault, List<String> inReasons, String... inAllowed)
	{
		String v = value(inSetting, inId);
		if (v == null)
		{
			return inDefault;
		}
		for (String a : inAllowed)
		{
			if (a.equals(v))
			{
				return a;
			}
		}
		inReasons.add(inId + "_invalid");
		return inDefault;
	}

	/**
	 * Freshness of a topic or subtopic (spec section 3): "al_dia" | "conviene_repasar" | "necesita_repaso" | null (nothing answered).
	 * al_dia: level today >= lower bound of the earned band - margin. necesita_repaso (wins): level today < lower bound of the
	 * required level - margin, only while the earned band >= required (a learner below it is covered by requiredgaps).
	 */
	public static String freshness(Integer inPercentToday, String inBand, String inRequired, int inCompetentmin, int inExpertmin, int inMargin)
	{
		if (inPercentToday == null || inBand == null)
		{
			return null;
		}
		if (inRequired != null && LearningEngine.levelIndex(inBand) >= LearningEngine.levelIndex(inRequired) && inPercentToday < lowerBound(inRequired, inCompetentmin, inExpertmin) - inMargin)
		{
			return "necesita_repaso";
		}
		return inPercentToday >= lowerBound(inBand, inCompetentmin, inExpertmin) - inMargin ? "al_dia" : "conviene_repasar";
	}

	private static int lowerBound(String inLevel, int inCompetentmin, int inExpertmin)
	{
		return "expert".equals(inLevel) ? inExpertmin : "competent".equals(inLevel) ? inCompetentmin : 0;
	}

	static double clampK(double k)
	{
		return Math.min(K_MAX, Math.max(K_MIN, k));
	}

	static double initialD(double g)
	{
		return W[4] - Math.exp(W[5] * (g - 1)) + 1;
	}

	static double clampD(double d)
	{
		return Math.min(10, Math.max(1, d));
	}

	static double nextD(double d, int g)
	{
		double delta = -W[6] * (g - 3);
		double damped = d + (10 - d) * delta / 9.0;
		return clampD(W[7] * initialD(4) + (1 - W[7]) * damped);
	}

	static double recalled(double d, double s, double r, int g)
	{
		return s * (1 + Math.exp(W[8]) * (11 - d) * Math.pow(s, -W[9]) * (Math.exp((1 - r) * W[10]) - 1) * (g == HARD ? W[15] : 1));
	}

	static double forget(double d, double s, double r)
	{
		double longTerm = W[11] * Math.pow(d, -W[12]) * (Math.pow(s + 1, W[13]) - 1) * Math.exp((1 - r) * W[14]);
		return Math.min(longTerm, s / Math.exp(W[17] * W[18]));
	}

	static double shortTerm(double s, int g)
	{
		double inc = Math.exp(W[17] * (g - 3 + W[18])) * Math.pow(s, -W[19]);
		return s * (g == AGAIN ? inc : Math.max(inc, 1.0));
	}
}
