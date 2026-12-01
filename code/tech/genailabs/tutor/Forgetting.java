package tech.genailabs.tutor;

import java.util.Date;
import java.util.List;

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
