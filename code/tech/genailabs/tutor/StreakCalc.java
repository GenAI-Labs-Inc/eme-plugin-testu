package tech.genailabs.tutor;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;

/**
 * Calendar-day streak (spec 2026-11-30 §2): a day counts when its Daily Challenge was finished; org rest days, planned pauses and
 * shift rest days are skipped (neither count nor break); a gap of missed days is covered by protectors when enough are held. Days
 * before In.since keep the legacy rule (weekends skipped, no pauses, shifts or protectors). All days are org-local. Pure.
 */
public final class StreakCalc
{
	public static final int[] MILESTONES = {3, 7, 14, 30, 60, 100};

	/** A shift pattern valid from validfrom on. anchor = a first day off; on/off = days on / off (off <= 0 = no shift). */
	public static final class Shift
	{
		public LocalDate validfrom, anchor;
		public int on, off;
	}

	public static final class Pause
	{
		public String id;
		public LocalDate from, to;
		public String reason;
	}

	public static final class In
	{
		public LocalDate today, since; // since = testu_streak_since; days before it use the legacy rule (null = none)
		public Set<LocalDate> done = new HashSet<>(); // finished Daily Challenge days
		public Map<LocalDate, int[]> progress = new HashMap<>(); // day -> {answered, total}
		public Set<DayOfWeek> orgRest = EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY);
		public List<Pause> pauses = new ArrayList<>();
		public List<Shift> shifts = new ArrayList<>();
		public int protectorsEvery = 7, protectorsMax = 2;
	}

	public static final class Out
	{
		public int streak, best, protectors, nextMilestone, daysAway;
		public boolean pausedToday;
		public LocalDate first; // first ever done day, null = none; days before it show "none" (no activity)

		public Pause pause; // running or next upcoming, else null
		public List<LocalDate> earns = new ArrayList<>(), uses = new ArrayList<>();
		public Map<LocalDate, String> states = new TreeMap<>(); // every day walked, plus today
	}

	private StreakCalc()
	{
	}

	public static Out compute(In in)
	{
		Out o = new Out();
		LocalDate first = null;
		for (LocalDate d : in.done)
		{
			first = first == null || d.isBefore(first) ? d : first;
		}
		boolean todayDone = in.done.contains(in.today);
		int run = 0, best = 0, held = 0, sinceEarn = 0;
		List<LocalDate> block = new ArrayList<>(); // buffered missed days (new rule), resolved at the next counted day or the walk's end
		LocalDate end = todayDone ? in.today : in.today.minusDays(1);
		for (LocalDate d = first; d != null && !d.isAfter(end); d = d.plusDays(1))
		{
			String skip = skipKind(in, d);
			if (in.done.contains(d) && !(legacy(in, d) && skip != null)) // call 1: a legacy weekend done day is plain rest
			{
				int[] r = resolve(block, run, held, o);
				run = r[0]; held = r[1]; sinceEarn = r[0] == 0 ? 0 : sinceEarn;
				run++;
				best = Math.max(best, run);
				o.states.put(d, d.equals(in.today) ? "today" : "done");
				if (!legacy(in, d) && in.protectorsEvery > 0 && ++sinceEarn >= in.protectorsEvery)
				{
					sinceEarn = 0; // ponytail: no banking; at the cap the step is lost (ruling c)
					if (held < in.protectorsMax)
					{
						held++;
						o.earns.add(d);
					}
				}
			}
			else if (skip != null)
			{
				o.states.put(d, skip); // a skip inside a missed block does not end it
			}
			else if (legacy(in, d))
			{
				o.states.put(d, "missed");
				run = 0; // legacy: breaks at once, no protector
				sinceEarn = 0;
			}
			else
			{
				block.add(d);
			}
		}
		int[] r = resolve(block, run, held, o);
		run = r[0]; held = r[1];
		o.streak = run;
		o.best = best;
		o.first = first;
		o.protectors = held;
		o.nextMilestone = nextMilestone(best);
		if (!todayDone)
		{
			int[] p = in.progress.get(in.today);
			String skip = skipKind(in, in.today);
			o.states.put(in.today, p != null && p[0] > 0 ? "partial" : skip != null ? skip : "pending");
		}
		o.pausedToday = "paused".equals(skipKind(in, in.today));
		for (Pause p : in.pauses)
		{
			if (p.to.isBefore(in.today))
			{
				continue;
			}
			if (o.pause == null || p.from.isBefore(o.pause.from)) // pauses never overlap: the earliest not ended is the running one if any
			{
				o.pause = p;
			}
		}
		// daysAway: back from yesterday over missed/protected/paused/shiftrest days; org rest passed over, stops at a done day (call 7)
		for (LocalDate d = in.today.minusDays(1); first != null && !d.isBefore(first); d = d.minusDays(1))
		{
			String s = o.states.get(d);
			if ("done".equals(s))
			{
				break;
			}
			if (!"rest".equals(s) && !orgRestDay(in, d))
			{
				o.daysAway++;
			}
		}
		return o;
	}

	/** Missed block of k days: covered (k protectors spent oldest-first) if run > 0 and held >= k, else the run breaks. {run, held}. */
	private static int[] resolve(List<LocalDate> inBlock, int inRun, int inHeld, Out o)
	{
		int k = inBlock.size();
		if (k == 0)
		{
			return new int[] {inRun, inHeld};
		}
		boolean covered = inRun > 0 && inHeld >= k;
		for (LocalDate d : inBlock)
		{
			o.states.put(d, covered ? "protected" : "missed");
		}
		if (covered)
		{
			o.uses.addAll(inBlock);
		}
		inBlock.clear();
		return covered ? new int[] {inRun, inHeld - k} : new int[] {0, inHeld};
	}

	private static boolean legacy(In in, LocalDate d)
	{
		return in.since != null && d.isBefore(in.since);
	}

	/** True when d would be an org rest day for this learner (no active shift; legacy: the weekend). */
	static boolean orgRestDay(In in, LocalDate d)
	{
		if (legacy(in, d))
		{
			return d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY;
		}
		return shiftOf(in, d) == null && in.orgRest.contains(d.getDayOfWeek());
	}

	/** The shift valid on d (greatest validfrom <= d), or null when none or it is "none" (off <= 0). */
	private static Shift shiftOf(In in, LocalDate d)
	{
		Shift best = null;
		for (Shift s : in.shifts)
		{
			if (!s.validfrom.isAfter(d) && (best == null || s.validfrom.isAfter(best.validfrom)))
			{
				best = s;
			}
		}
		return best == null || best.off <= 0 || best.anchor == null ? null : best;
	}

	/** "paused" | "shiftrest" | "rest" | null; precedence paused > shift > org rest. Legacy days (before since): weekend -> "rest". */
	public static String skipKind(In in, LocalDate d)
	{
		if (legacy(in, d))
		{
			return d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY ? "rest" : null;
		}
		for (Pause p : in.pauses)
		{
			if (!d.isBefore(p.from) && !d.isAfter(p.to))
			{
				return "paused";
			}
		}
		Shift s = shiftOf(in, d);
		if (s != null)
		{
			return Math.floorMod(ChronoUnit.DAYS.between(s.anchor, d), s.on + s.off) < s.off ? "shiftrest" : null; // org rest ignored (call 3)
		}
		return in.orgRest.contains(d.getDayOfWeek()) ? "rest" : null;
	}

	/** State of d for the strip/calendar: walked state, else future / skip / missed; a missed day with answers shows "partial". */
	private static String stateOf(Out o, In in, LocalDate d)
	{
		String s = o.states.get(d);
		if (s == null)
		{
			String skip = skipKind(in, d);
			boolean beforeFirst = o.first == null || d.isBefore(o.first);
			s = d.isAfter(in.today) ? "future" : skip != null ? skip : beforeFirst ? "norun" : "missed";
		}
		int[] p = in.progress.get(d);
		boolean tried = p != null && p[0] > 0;
		return "norun".equals(s) ? (tried ? "partial" : "none") : "missed".equals(s) && tried ? "partial" : s;
	}

	/** Mon..Sun of in.today: {date, state, answered, total} (same shape as the legacy streakweek). */
	public static JSONArray week(Out o, In in)
	{
		JSONArray week = new JSONArray();
		LocalDate monday = in.today.with(DayOfWeek.MONDAY);
		for (int i = 0; i < 7; i++)
		{
			LocalDate d = monday.plusDays(i);
			int[] p = in.progress.getOrDefault(d, new int[2]);
			JSONObject j = new JSONObject();
			j.put("date", d.toString());
			j.put("state", stateOf(o, in, d));
			j.put("answered", p[0]);
			j.put("total", p[1]);
			week.add(j);
		}
		return week;
	}

	/**
	 * A week()/month() state in the vocabulary apps before streakinfo.week know: today meant "nothing answered yet" (now pending),
	 * and rest was the only skip kind (none = no activity on record, also rest for them).
	 */
	public static String legacyState(String inState)
	{
		switch (String.valueOf(inState))
		{
			case "today": return "done";
			case "pending": return "today";
			case "paused": case "shiftrest": case "protected": case "none": return "rest";
			default: return inState;
		}
	}

	/** Copy of week() with legacyState applied: state.json streakweek for old apps. */
	public static JSONArray legacyWeek(JSONArray inWeek)
	{
		JSONArray out = new JSONArray();
		for (Object o : inWeek)
		{
			JSONObject j = new JSONObject((JSONObject) o);
			j.put("state", legacyState((String) j.get("state")));
			out.add(j);
		}
		return out;
	}

	/** {date, state} for each day of inMonth. */
	public static JSONArray month(Out o, In in, YearMonth inMonth)
	{
		JSONArray days = new JSONArray();
		for (int i = 1; i <= inMonth.lengthOfMonth(); i++)
		{
			LocalDate d = inMonth.atDay(i);
			JSONObject j = new JSONObject();
			j.put("date", d.toString());
			j.put("state", stateOf(o, in, d));
			days.add(j);
		}
		return days;
	}

	/** The smallest milestone above inBest; 0 past the last. */
	public static int nextMilestone(int inBest)
	{
		for (int m : MILESTONES)
		{
			if (m > inBest)
			{
				return m;
			}
		}
		return 0;
	}

	/** testu_restdays: ISO weekday numbers, "6,7" -> {SAT, SUN}; blank -> {} (org without rest days); null -> {SAT, SUN}. */
	public static Set<DayOfWeek> parseRestDays(String inSetting)
	{
		if (inSetting == null)
		{
			return EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY);
		}
		Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
		for (String t : inSetting.split(","))
		{
			try
			{
				int n = Integer.parseInt(t.trim());
				if (n >= 1 && n <= 7)
				{
					days.add(DayOfWeek.of(n));
				}
			}
			catch (NumberFormatException e)
			{
				// ignore junk tokens
			}
		}
		return days;
	}

	/**
	 * {maxdays, yeardays}: the most generous of the org values and the learner's job profiles (inPolicy: jobrole -> {maxdays, yeardays}).
	 * yeardays 0 = no yearly limit and wins.
	 */
	public static int[] pauseLimits(Map<String, int[]> inPolicy, Collection<String> inJobroles, int inOrgMax, int inOrgYear)
	{
		int max = inOrgMax, year = inOrgYear;
		for (String r : inJobroles == null ? java.util.Collections.<String>emptyList() : inJobroles)
		{
			int[] p = inPolicy == null ? null : inPolicy.get(r);
			if (p != null)
			{
				max = Math.max(max, p[0]);
				year = year == 0 || p[1] == 0 ? 0 : Math.max(year, p[1]);
			}
		}
		return new int[] {max, year};
	}

	/** null when from..to may be saved, else bad_range | past_start | too_long | overlap | year_limit. inLimits = pauseLimits(...). */
	public static String validatePause(In in, LocalDate from, LocalDate to, int[] inLimits)
	{
		if (from == null || to == null || to.isBefore(from))
		{
			return "bad_range";
		}
		if (from.isBefore(in.today))
		{
			return "past_start";
		}
		long days = ChronoUnit.DAYS.between(from, to) + 1;
		if (days > inLimits[0])
		{
			return "too_long";
		}
		for (Pause p : in.pauses)
		{
			if (!p.from.isAfter(to) && !p.to.isBefore(from))
			{
				return "overlap";
			}
		}
		// ponytail: the new pause counts fully against from's year even when it crosses New Year
		return inLimits[1] > 0 && pausedDaysIn(in.pauses, from.getYear()) + days > inLimits[1] ? "year_limit" : null;
	}

	/** Days of inPauses inside calendar year inYear (each pause clipped to the year). */
	public static int pausedDaysIn(List<Pause> inPauses, int inYear)
	{
		long n = 0;
		for (Pause p : inPauses)
		{
			LocalDate a = p.from.getYear() < inYear ? LocalDate.of(inYear, 1, 1) : p.from;
			LocalDate b = p.to.getYear() > inYear ? LocalDate.of(inYear, 12, 31) : p.to;
			n += b.isBefore(a) ? 0 : ChronoUnit.DAYS.between(a, b) + 1;
		}
		return (int) n;
	}
}
