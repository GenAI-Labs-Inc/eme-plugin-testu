import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.*;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import tech.genailabs.tutor.LearningEngine;
import tech.genailabs.tutor.StreakCalc;
import tech.genailabs.tutor.StreakCalc.*;

/** Pure checks of StreakCalc (spec 2026-11-30 §2). Run: sh tools/wcheck.sh StreakCalcCheck */
public class StreakCalcCheck
{
	static int failures = 0;
	static final LocalDate TODAY = LocalDate.parse("2026-11-26"); // Thursday
	static final Set<DayOfWeek> WEEKEND = EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY);

	public static void main(String[] args)
	{
		In in = in("2026-11-23", "2026-11-24", "2026-11-25");
		Out o = StreakCalc.compute(in);
		check("basicRun", o.streak == 3 && "pending".equals(o.states.get(TODAY)));

		in.done.add(TODAY);
		o = StreakCalc.compute(in);
		check("todayCounts", o.streak == 4 && o.best == 4 && "today".equals(o.states.get(TODAY)));

		o = StreakCalc.compute(in("2026-11-23", "2026-11-24", "2026-11-25"));
		check("todayNeverMissed", o.streak == 3 && "pending".equals(o.states.get(TODAY)) && !o.states.containsValue("missed"));

		in = in("2026-11-25");
		in.progress.put(TODAY, new int[] {2, 8});
		o = StreakCalc.compute(in);
		check("partialToday", "partial".equals(o.states.get(TODAY)) && o.streak == 1);

		in = in("2026-11-20", "2026-11-23");
		in.today = d("2026-11-24"); // Tuesday
		in.orgRest = WEEKEND;
		o = StreakCalc.compute(in);
		check("weekendRest", o.streak == 2 && "rest".equals(o.states.get(d("2026-11-21"))) && "rest".equals(o.states.get(d("2026-11-22"))));

		in = in("2026-11-20", "2026-11-23");
		in.today = d("2026-11-24");
		in.orgRest = StreakCalc.parseRestDays("");
		o = StreakCalc.compute(in);
		check("emptyRestDays", in.orgRest.isEmpty() && o.streak == 1 && "missed".equals(o.states.get(d("2026-11-21"))) && "missed".equals(o.states.get(d("2026-11-22"))));
		check("parseRestDays", StreakCalc.parseRestDays("6,7").equals(WEEKEND) && StreakCalc.parseRestDays(null).equals(WEEKEND)
			&& StreakCalc.parseRestDays(" 1 , x, 9").equals(EnumSet.of(DayOfWeek.MONDAY)));
		check("parseRestDays 0 = no rest days (the sentinel streakPolicy.json saves for an empty list)", StreakCalc.parseRestDays("0").isEmpty());

		in = in("2026-11-13", "2026-11-23", "2026-11-24", "2026-11-25");
		in.orgRest = WEEKEND;
		in.pauses.add(pause("p1", "2026-11-16", "2026-11-20"));
		o = StreakCalc.compute(in);
		boolean paused = true;
		for (int i = 16; i <= 20; i++) paused &= "paused".equals(o.states.get(d("2026-11-" + i)));
		check("pauseSkips", o.streak == 4 && paused);

		in = in("2026-11-20", "2026-11-21", "2026-11-23", "2026-11-24", "2026-11-25");
		in.orgRest = WEEKEND;
		o = StreakCalc.compute(in);
		check("doneOnSkipCounts", o.streak == 5 && "done".equals(o.states.get(d("2026-11-21"))));

		// 7x7, first day off 2026-11-28: off 28..Dec 4 and, backwards, 14..20; on 21..27 (Sat 21 / Sun 22 included: org rest ignored)
		in = in();
		in.orgRest = WEEKEND;
		in.shifts.add(shift("2026-10-01", "2026-11-28", 7, 7));
		check("shiftRest", "shiftrest".equals(StreakCalc.skipKind(in, d("2026-11-14"))) && "shiftrest".equals(StreakCalc.skipKind(in, d("2026-11-20")))
			&& StreakCalc.skipKind(in, d("2026-11-21")) == null && StreakCalc.skipKind(in, d("2026-11-22")) == null
			&& StreakCalc.skipKind(in, d("2026-11-27")) == null && "shiftrest".equals(StreakCalc.skipKind(in, d("2026-11-28")))
			&& "shiftrest".equals(StreakCalc.skipKind(in, d("2026-12-04"))) && StreakCalc.skipKind(in, d("2026-12-05")) == null);

		In a = in(); a.shifts.add(shift("2026-10-01", "2026-10-01", 7, 7));
		In ab = in(); ab.shifts.add(shift("2026-10-01", "2026-10-01", 7, 7)); ab.shifts.add(shift("2026-11-20", "2026-11-20", 4, 3));
		boolean kept = true, changed = false;
		for (LocalDate x = d("2026-10-01"); x.isBefore(d("2026-12-31")); x = x.plusDays(1))
		{
			boolean same = Objects.equals(StreakCalc.skipKind(a, x), StreakCalc.skipKind(ab, x));
			if (x.isBefore(d("2026-11-20"))) kept &= same; else changed |= !same;
		}
		check("shiftHistoryKept", kept && changed && "shiftrest".equals(StreakCalc.skipKind(ab, d("2026-11-22"))));

		In s1 = in(); s1.shifts.add(shift("2026-01-01", "2026-11-28", 7, 7));
		In s2 = in(); s2.shifts.add(shift("2026-01-01", "2026-11-14", 7, 7));
		boolean equal = true;
		for (int i = 1; i <= 30; i++) equal &= Objects.equals(StreakCalc.skipKind(s1, d("2026-11-" + (i < 10 ? "0" : "") + i)), StreakCalc.skipKind(s2, d("2026-11-" + (i < 10 ? "0" : "") + i)));
		check("anchorEitherSide", equal);

		in = in(); in.shifts.add(shift("2026-10-01", "2026-10-01", 7, 7)); in.shifts.add(shift("2026-11-20", "2026-11-28", 0, 0)); in.orgRest = WEEKEND;
		check("shiftNoneBackToOrgRest", "rest".equals(StreakCalc.skipKind(in, d("2026-11-21"))) && StreakCalc.skipKind(in, d("2026-11-23")) == null);

		o = StreakCalc.compute(range("2026-11-12", "2026-11-25"));
		check("protectorEarn", o.protectors == 2 && o.earns.size() == 2 && o.earns.get(0).equals(d("2026-11-18")) && o.streak == 14);

		o = StreakCalc.compute(range("2026-11-05", "2026-11-25"));
		check("protectorCap", o.protectors == 2 && o.earns.size() == 2);

		in = range("2026-11-17", "2026-11-23"); in.done.add(d("2026-11-25"));
		o = StreakCalc.compute(in);
		check("protectorSaves", "protected".equals(o.states.get(d("2026-11-24"))) && o.uses.size() == 1 && o.streak == 8 && o.protectors == 0);

		in = range("2026-11-13", "2026-11-19"); in.done.addAll(range("2026-11-22", "2026-11-25").done);
		o = StreakCalc.compute(in);
		check("protectorAllOrNothing", o.uses.isEmpty() && o.streak == 4 && o.protectors == 1 && "missed".equals(o.states.get(d("2026-11-20"))) && "missed".equals(o.states.get(d("2026-11-21"))));

		// run 0 with protectors held is only reachable after a break; a trailing gap longer than held spends none and breaks
		in = range("2026-11-13", "2026-11-19"); // held 1, run 7
		o = StreakCalc.compute(in); // 20..25 missed (6 days) > held -> none spent
		check("protectorNotOnZero", o.uses.isEmpty() && o.streak == 0 && o.protectors == 1);

		in = in("2026-11-20", "2026-11-23", "2026-11-24", "2026-11-25");
		in.since = d("2026-11-25");
		o = StreakCalc.compute(in);
		check("legacyBeforeSince", "rest".equals(o.states.get(d("2026-11-22"))) && o.streak == 4);

		in = in("2026-11-13");
		in.orgRest = WEEKEND;
		in.pauses.add(pause("p1", "2026-11-16", "2026-11-25"));
		o = StreakCalc.compute(in);
		check("daysAwayPause", o.daysAway == 8 && o.streak == 1); // 10 paused days minus Sat 21 / Sun 22 (org rest, passed over)

		in = in("2026-11-20");
		in.orgRest = WEEKEND;
		o = StreakCalc.compute(in);
		check("daysAwayMissed", o.daysAway == 3); // Mon 23..Wed 25 missed, weekend passed over, stops at done Fri 20

		check("daysAwayFirstEver", StreakCalc.compute(in()).daysAway == 0 && StreakCalc.compute(in("2026-11-26")).daysAway == 0);

		check("nextMilestone", StreakCalc.nextMilestone(12) == 14 && StreakCalc.nextMilestone(100) == 0 && StreakCalc.nextMilestone(0) == 3
			&& StreakCalc.compute(range("2026-11-14", "2026-11-25")).nextMilestone == 14);

		check("dayBoundaryOrgZone", LearningEngine.challengeDate(Date.from(java.time.Instant.parse("2026-11-26T04:58:00Z")), ZoneId.of("America/Lima")).equals(d("2026-11-25")));

		Map<String, int[]> policy = new HashMap<>();
		policy.put("supervisor", new int[] {21, 0});
		policy.put("operador", new int[] {10, 40});
		int[] lim = StreakCalc.pauseLimits(policy, Arrays.asList("supervisor", "operador"), 14, 30);
		int[] org = StreakCalc.pauseLimits(policy, Collections.emptyList(), 14, 30);
		check("pauseLimits", lim[0] == 21 && lim[1] == 0 && org[0] == 14 && org[1] == 30);

		in = in();
		in.pauses.add(pause("p1", "2026-12-10", "2026-12-12"));
		int[] l1430 = {14, 30};
		check("validatePause", "past_start".equals(StreakCalc.validatePause(in, d("2026-11-25"), d("2026-11-27"), l1430))
			&& "too_long".equals(StreakCalc.validatePause(in, d("2026-11-26"), d("2026-12-10"), l1430))
			&& "overlap".equals(StreakCalc.validatePause(in, d("2026-12-01"), d("2026-12-10"), l1430))
			&& "bad_range".equals(StreakCalc.validatePause(in, d("2026-12-05"), d("2026-12-01"), l1430))
			&& StreakCalc.validatePause(in, d("2026-11-26"), d("2026-12-09"), l1430) == null);
		in = in();
		in.pauses.add(pause("a", "2026-01-01", "2026-01-10"));
		in.pauses.add(pause("b", "2026-02-01", "2026-02-10"));
		check("validatePauseYear", "year_limit".equals(StreakCalc.validatePause(in, d("2026-12-01"), d("2026-12-14"), l1430))
			&& StreakCalc.validatePause(in, d("2026-12-01"), d("2026-12-10"), l1430) == null
			&& StreakCalc.validatePause(in, d("2026-12-01"), d("2026-12-14"), new int[] {14, 0}) == null);

		in = in("2026-11-23", "2026-11-25");
		in.orgRest = WEEKEND;
		in.progress.put(d("2026-11-24"), new int[] {3, 6});
		in.progress.put(d("2026-11-25"), new int[] {6, 6});
		in.pauses.add(pause("p", "2026-12-01", "2026-12-03"));
		o = StreakCalc.compute(in);
		JSONArray w = StreakCalc.week(o, in);
		JSONObject tue = (JSONObject) w.get(1), wed = (JSONObject) w.get(2), fri = (JSONObject) w.get(4), sat = (JSONObject) w.get(5);
		check("weekShape", w.size() == 7 && "2026-11-23".equals(((JSONObject) w.get(0)).get("date")) && "2026-11-29".equals(((JSONObject) w.get(6)).get("date"))
			&& "partial".equals(tue.get("state")) && Integer.valueOf(3).equals(tue.get("answered")) && Integer.valueOf(6).equals(tue.get("total"))
			&& "done".equals(wed.get("state")) && "pending".equals(((JSONObject) w.get(3)).get("state")) && "future".equals(fri.get("state"))
			&& "future".equals(sat.get("state")) && Integer.valueOf(0).equals(fri.get("total")));
		JSONArray mo = StreakCalc.month(o, in, YearMonth.of(2026, 11));
		check("monthShape", mo.size() == 30 && "rest".equals(((JSONObject) mo.get(0)).get("state")) && "none".equals(((JSONObject) mo.get(1)).get("state")) // Sun 1 org rest; Mon 2 before the first done day
			&& "partial".equals(((JSONObject) mo.get(23)).get("state"))
			&& "done".equals(((JSONObject) mo.get(22)).get("state")) && "future".equals(((JSONObject) mo.get(29)).get("state")));
		check("pauseUpcoming", o.pause != null && "p".equals(o.pause.id) && !o.pausedToday);
		in.pauses.add(pause("now", "2026-11-26", "2026-11-27"));
		o = StreakCalc.compute(in);
		check("pauseRunning", o.pause != null && "now".equals(o.pause.id) && o.pausedToday && "paused".equals(o.states.get(TODAY)));

		List<Pause> year = Arrays.asList(pause("a", "2026-03-01", "2026-03-10"), pause("b", "2026-11-16", "2026-11-20"), pause("c", "2025-12-30", "2026-01-02"));
		check("pauseLeftYear", 30 - StreakCalc.pausedDaysIn(year.subList(0, 2), 2026) == 15 && StreakCalc.pausedDaysIn(year, 2025) == 2
			&& StreakCalc.pausedDaysIn(year, 2026) == 17);

		// call 1: a done day before since on a weekend is plain rest (old rule ignored weekend days)
		in = in("2026-11-20", "2026-11-21", "2026-11-23", "2026-11-24", "2026-11-25");
		in.since = d("2026-11-25");
		o = StreakCalc.compute(in);
		check("legacyWeekendDoneIsRest", o.streak == 4 && o.best == 4 && "rest".equals(o.states.get(d("2026-11-21"))));

		// Fri 20 missed, Sat/Sun rest, Mon 23 missed: a block of 2 with 1 held -> none spent, the streak breaks
		in = range("2026-11-13", "2026-11-19"); in.done.add(d("2026-11-24")); in.done.add(d("2026-11-25"));
		in.orgRest = WEEKEND;
		o = StreakCalc.compute(in);
		check("skipInsideBlock", o.uses.isEmpty() && o.protectors == 1 && o.streak == 2 && "missed".equals(o.states.get(d("2026-11-20")))
			&& "rest".equals(o.states.get(d("2026-11-21"))) && "missed".equals(o.states.get(d("2026-11-23"))));

		in = in("2026-11-25");
		in.progress.put(d("2026-11-23"), new int[] {2, 6});
		o = StreakCalc.compute(in);
		w = StreakCalc.week(o, in);
		JSONArray empty = StreakCalc.week(StreakCalc.compute(in()), in());
		check("beforeFirstIsNone", "partial".equals(((JSONObject) w.get(0)).get("state")) && "none".equals(((JSONObject) w.get(1)).get("state"))
			&& "done".equals(((JSONObject) w.get(2)).get("state")) && "none".equals(((JSONObject) empty.get(0)).get("state"))
			&& "pending".equals(((JSONObject) empty.get(3)).get("state")));

		check("pauseLimitsNullRoles", Arrays.equals(StreakCalc.pauseLimits(policy, null, 14, 30), new int[] {14, 30}));

		// Old apps read streakweek in the legacy vocabulary (today = nothing answered yet); new states fold into rest.
		String[][] legacy = {{"done", "done"}, {"today", "done"}, {"pending", "today"}, {"partial", "partial"}, {"missed", "missed"},
			{"future", "future"}, {"rest", "rest"}, {"paused", "rest"}, {"shiftrest", "rest"}, {"protected", "rest"}, {"none", "rest"}};
		boolean allLegacy = true;
		for (String[] p : legacy) allLegacy &= p[1].equals(StreakCalc.legacyState(p[0]));
		check("legacyState", allLegacy);
		in = in("2026-11-25");
		in.progress.put(d("2026-11-24"), new int[] {3, 6});
		w = StreakCalc.week(StreakCalc.compute(in), in);
		JSONArray lw = StreakCalc.legacyWeek(w);
		check("legacyWeek", lw.size() == 7 && "today".equals(((JSONObject) lw.get(3)).get("state")) && "pending".equals(((JSONObject) w.get(3)).get("state"))
			&& Long.valueOf(3).equals(((Number) ((JSONObject) lw.get(1)).get("answered")).longValue()) && "2026-11-24".equals(((JSONObject) lw.get(1)).get("date")));

		if (failures > 0)
		{
			System.out.println("StreakCalcCheck: " + failures + " failure(s)");
			System.exit(1);
		}
		System.out.println("StreakCalcCheck: all ok");
	}

	static void check(String name, boolean cond)
	{
		System.out.println((cond ? "ok: " : "FAIL: ") + name);
		if (!cond) failures++;
	}

	static LocalDate d(String s) { return LocalDate.parse(s); }

	/** today = 2026-11-26, no org rest days (set per case), no legacy cut-off. */
	static In in(String... done)
	{
		In in = new In();
		in.today = TODAY;
		in.orgRest = EnumSet.noneOf(DayOfWeek.class);
		for (String s : done) in.done.add(d(s));
		return in;
	}

	/** in() with every day from..to done. */
	static In range(String from, String to)
	{
		In in = in();
		for (LocalDate x = d(from); !x.isAfter(d(to)); x = x.plusDays(1)) in.done.add(x);
		return in;
	}

	static Pause pause(String id, String from, String to)
	{
		Pause p = new Pause(); p.id = id; p.from = d(from); p.to = d(to); p.reason = "vacation";
		return p;
	}

	static Shift shift(String validfrom, String anchor, int on, int off)
	{
		Shift s = new Shift(); s.validfrom = d(validfrom); s.anchor = d(anchor); s.on = on; s.off = off;
		return s;
	}
}
