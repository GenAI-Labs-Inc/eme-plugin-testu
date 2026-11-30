import java.time.LocalDate;
import org.json.simple.JSONObject;
import org.openedit.data.BaseData;
import tech.genailabs.tutor.AreaMetric;
import tech.genailabs.tutor.LearningEngine;
import tech.genailabs.tutor.StreakCalc;

/** Pure checks of AreaMetric. Run: sh tools/wcheck.sh AreaMetricCheck */
public class AreaMetricCheck
{
	static int failures = 0;

	public static void main(String[] args)
	{
		java.util.Map<String, Boolean> m = new java.util.LinkedHashMap<>();
		m.put("a", true); m.put("b", true); m.put("c", true); m.put("d", false);
		check("weekPercent3of4", java.util.Arrays.equals(AreaMetric.weekPercent(m), new int[] {4, 3, 75}));
		m.put("e", false); m.put("f", false);
		check("weekPercentRounds", java.util.Arrays.equals(AreaMetric.weekPercent(m), new int[] {6, 3, 50}));
		check("weekPercentEmpty", java.util.Arrays.equals(AreaMetric.weekPercent(new java.util.HashMap<>()), new int[] {0, 0, 0}));

		check("hiddenUnderK", AreaMetric.forState(new int[] {5, 4, 80}, "Mina", 80, 5) == null); // 4 others
		check("hiddenNoRow", AreaMetric.forState(null, "Mina", 80, 5) == null);
		JSONObject j = AreaMetric.forState(new int[] {6, 5, 83}, "Mina", 80, 5);
		check("shownAtK", j != null && "Mina".equals(j.get("label")) && Long.valueOf(83).equals(((Number) j.get("percent")).longValue()) && Long.valueOf(80).equals(((Number) j.get("goal")).longValue()) && Boolean.TRUE.equals(j.get("met")));
		check("notMet", Boolean.FALSE.equals(AreaMetric.forState(new int[] {6, 3, 50}, "Mina", 80, 5).get("met")));
		j = AreaMetric.forState(new int[] {6, 3, 50}, "Mina", 0, 5);
		check("goalZeroNull", j != null && j.get("goal") == null && Boolean.FALSE.equals(j.get("met")));

		BaseData u = new BaseData();
		check("areaOrg", "org".equals(AreaMetric.areaOf(u, null)));
		u.setValue("primaryjobrole", "minero");
		check("areaPrimary", "minero".equals(AreaMetric.areaOf(u, null)));
		LearningEngine.Learner l = new LearningEngine.Learner();
		l.primaryjobrole = "geologo";
		check("areaLearnerWins", "geologo".equals(AreaMetric.areaOf(u, l)));
		check("countsLearner", AreaMetric.countsInArea("u1", u));
		check("skipsAgentId", !AreaMetric.countsInArea("agent", u));
		BaseData x = new BaseData(); x.setValue("role", "agent");
		check("skipsAgentRole", !AreaMetric.countsInArea("u2", x));
		x = new BaseData(); x.setValue("internal", "true");
		check("skipsInternal", !AreaMetric.countsInArea("u3", x));
		x = new BaseData(); x.setValue("enabled", "false");
		check("skipsDisabled", !AreaMetric.countsInArea("u4", x));

		// metDays: Mon 2026-11-23 .. Sun 11-29; rest = Sat/Sun
		StreakCalc.In in = new StreakCalc.In();
		in.today = d("2026-11-26");
		in.since = d("2026-01-01");
		for (String s : new String[] {"2026-11-23", "2026-11-24", "2026-11-25"}) in.done.add(d(s));
		check("metUpToYesterday", AreaMetric.metDays(in, d("2026-11-23"), d("2026-11-25")));
		in.done.remove(d("2026-11-24"));
		check("missedDayNotMet", !AreaMetric.metDays(in, d("2026-11-23"), d("2026-11-25")));
		in.pauses.add(pause("2026-11-24", "2026-11-24"));
		check("pausedDaySkipped", AreaMetric.metDays(in, d("2026-11-23"), d("2026-11-25")));
		in.done.clear();
		check("noDoneDayNotMet", !AreaMetric.metDays(in, d("2026-11-23"), d("2026-11-25")));
		in.done.addAll(java.util.List.of(d("2026-11-23"), d("2026-11-25"), d("2026-11-26"), d("2026-11-27")));
		check("fullWeekWithRestMet", AreaMetric.metDays(in, d("2026-11-23"), d("2026-11-29")));
		check("weekEnd", AreaMetric.judgeEnd(in).equals(d("2026-11-26")));
		in.done.remove(d("2026-11-26"));
		check("weekEndNoToday", AreaMetric.judgeEnd(in).equals(d("2026-11-25")));

		System.out.println(failures == 0 ? "all ok" : failures + " FAILED");
		if (failures > 0) System.exit(1);
	}

	static StreakCalc.Pause pause(String from, String to)
	{
		StreakCalc.Pause p = new StreakCalc.Pause();
		p.id = "p"; p.from = d(from); p.to = d(to);
		return p;
	}

	static LocalDate d(String s) { return LocalDate.parse(s); }

	static void check(String name, boolean ok)
	{
		System.out.println((ok ? "ok   " : "FAIL ") + name);
		if (!ok) failures++;
	}
}
