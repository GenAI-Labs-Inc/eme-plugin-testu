package tech.genailabs.tutor;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.*;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;

/** The learner badge catalog and its pure rules (spec 2026-11-30 §4). Rows are stored by TestULearningModule; this class only decides. */
public final class Badges
{
	public static final List<String> CATALOG = List.of("first", "streak3", "streak5", "streak7", "streak14", "streak30", "streak60", "streak100",
		"subtopic", "competent", "expert", "fix", "passed", "area");
	/** Shown if earned, never newly earned. */
	public static final Set<String> LEGACY = Set.of("streak5");
	/** Full-screen celebration; the others get the recognition toast (the app decides, the server stores celebrated for all). */
	public static final Set<String> CELEBRATE = Set.of("streak7", "streak14", "streak30", "streak60", "streak100", "competent", "expert", "passed");
	private static final int[] MILESTONES = {3, 7, 14, 30, 60, 100};

	private Badges()
	{
	}

	/** Ids whose condition holds now (never LEGACY), in CATALOG order. */
	public static Set<String> earnedNow(int inBest, boolean inFirst, boolean inSubtopic, boolean inCompetent, boolean inExpert,
			boolean inFix, boolean inPassed, boolean inArea)
	{
		Set<String> out = new LinkedHashSet<>();
		boolean[] flags = new boolean[CATALOG.size()];
		for (int m : MILESTONES)
		{
			flags[CATALOG.indexOf("streak" + m)] = inBest >= m;
		}
		flags[CATALOG.indexOf("first")] = inFirst;
		flags[CATALOG.indexOf("subtopic")] = inSubtopic;
		flags[CATALOG.indexOf("competent")] = inCompetent;
		flags[CATALOG.indexOf("expert")] = inExpert;
		flags[CATALOG.indexOf("fix")] = inFix;
		flags[CATALOG.indexOf("passed")] = inPassed;
		flags[CATALOG.indexOf("area")] = inArea;
		for (int i = 0; i < flags.length; i++)
		{
			if (flags[i] && !LEGACY.contains(CATALOG.get(i)))
			{
				out.add(CATALOG.get(i));
			}
		}
		return out;
	}

	/** Earned now and not stored yet, in CATALOG order. Never deletes: a stored badge whose condition lapsed is simply not listed. */
	public static List<String> toCreate(Set<String> inEarnedNow, Set<String> inStored)
	{
		List<String> out = new ArrayList<>();
		for (String id : CATALOG)
		{
			if (inEarnedNow.contains(id) && !inStored.contains(id))
			{
				out.add(id);
			}
		}
		return out;
	}

	/**
	 * state.json badges, CATALOG order, [{id, earned, earnedat, celebrated}]. inStored: id -> {earnedat, celebrated}. Ids in inOff are
	 * omitted (hidden, never deleted); a legacy id is omitted unless earned. Does not touch inStored.
	 */
	public static JSONArray view(Map<String, JSONObject> inStored, Set<String> inOff)
	{
		JSONArray out = new JSONArray();
		for (String id : CATALOG)
		{
			JSONObject s = inStored.get(id);
			if (inOff.contains(id) || (s == null && LEGACY.contains(id)))
			{
				continue;
			}
			JSONObject row = new JSONObject();
			row.put("id", id);
			row.put("earned", s != null);
			row.put("earnedat", s == null ? null : s.get("earnedat"));
			row.put("celebrated", s != null && Boolean.TRUE.equals(s.get("celebrated")));
			out.add(row);
		}
		return out;
	}

	/**
	 * Backfill only a learner who predates the feature: no stored rows and a first activity before testu_streak_since. A new learner
	 * (first activity on/after since, or none yet) earns live, so their first badges celebrate.
	 */
	public static boolean isBackfill(boolean inStoredEmpty, LocalDate inFirstActivity, LocalDate inSince)
	{
		return inStoredEmpty && inFirstActivity != null && inSince != null && inFirstActivity.isBefore(inSince);
	}

	/** testu_badges_off: comma list of ids; blank = none. */
	public static Set<String> parseOff(String inSetting)
	{
		Set<String> out = new HashSet<>();
		if (inSetting != null)
		{
			for (String p : inSetting.split(","))
			{
				if (!p.trim().isEmpty())
				{
					out.add(p.trim());
				}
			}
		}
		return out;
	}

	/** The pre-2026-11 streak rule (backfill of streak5 only): longest run of finished workdays; weekends neither count nor break it. */
	public static int legacyBest(Collection<LocalDate> inDone)
	{
		int best = 0, run = 0;
		LocalDate prev = null;
		for (LocalDate d : new TreeSet<>(inDone))
		{
			if (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY)
			{
				continue;
			}
			LocalDate before = d.minusDays(1);
			while (before.getDayOfWeek() == DayOfWeek.SATURDAY || before.getDayOfWeek() == DayOfWeek.SUNDAY)
			{
				before = before.minusDays(1);
			}
			run = before.equals(prev) ? run + 1 : 1;
			best = Math.max(best, run);
			prev = d;
		}
		return best;
	}
}
