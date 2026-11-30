package tech.genailabs.tutor;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.entermediadb.asset.MediaArchive;
import org.json.simple.JSONObject;
import org.openedit.Data;
import org.openedit.data.Searcher;
import org.openedit.hittracker.HitTracker;

/**
 * Cooperative area metric (spec 2026-11-30 §5): the share of an area's active learners (an answer in the last 30 days) who finished the
 * Daily Challenge on every non-skipped day of the week so far. One areaweek row per area per week, written by the computemastery event.
 * Counts and percentages only; hidden under PEER_K other active learners. Off by default (testu_areacompare).
 */
public final class AreaMetric
{
	private AreaMetric()
	{
	}

	/** {active, met, percent} (percent rounded) of a user id -> met map. */
	public static int[] weekPercent(Map<String, Boolean> inMetByUser)
	{
		int met = 0;
		for (Boolean b : inMetByUser.values())
		{
			met += Boolean.TRUE.equals(b) ? 1 : 0;
		}
		int active = inMetByUser.size();
		return new int[] {active, met, active == 0 ? 0 : (int) Math.round(100.0 * met / active)};
	}

	/** The learner's area id: the primary job profile, else "org". */
	public static String areaOf(Data inUser, LearningEngine.Learner l)
	{
		// TODO areas project: the Áreas unit plugs in here (area = the learner's org unit)
		String p = l != null && l.primaryjobrole != null ? l.primaryjobrole : LearningEngine.primaryJobroleOf(inUser);
		return p == null || p.isEmpty() ? "org" : p;
	}

	/** state.json area: {label, percent, goal, met}; null when the row is missing or fewer than inPeerK OTHER active learners. goal <= 0 = null. */
	public static JSONObject forState(int[] inRow, String inLabel, int inGoal, int inPeerK)
	{
		if (inRow == null || inRow[0] - 1 < inPeerK)
		{
			return null;
		}
		JSONObject j = new JSONObject();
		j.put("label", inLabel);
		j.put("percent", inRow[2]);
		j.put("goal", inGoal > 0 ? inGoal : null);
		j.put("met", inGoal > 0 && inRow[2] >= inGoal);
		return j;
	}

	/** The last day judged for the current week: today when done, else yesterday. */
	public static LocalDate judgeEnd(StreakCalc.In in)
	{
		return in.done.contains(in.today) ? in.today : in.today.minusDays(1);
	}

	/** True when every non-skipped day of inFrom..inTo (own skips) is done and at least one day was done. in.done must cover the range. */
	public static boolean metDays(StreakCalc.In in, LocalDate inFrom, LocalDate inTo)
	{
		boolean any = false;
		for (LocalDate d = inFrom; !d.isAfter(inTo); d = d.plusDays(1))
		{
			if (in.done.contains(d))
			{
				any = true;
			}
			else if (StreakCalc.skipKind(in, d) == null)
			{
				return false;
			}
		}
		return any; // ponytail: a week with nothing done yet is not "met" (else every Monday morning reads 100 %)
	}

	/** The Monday of inDay's week, as the areaweek weekstart value. */
	static String weekStart(LocalDate inDay)
	{
		return inDay.with(DayOfWeek.MONDAY).toString();
	}

	/** {active, met, percent} of the stored areaweek row, or null. */
	static int[] rowOf(Data inRow)
	{
		return inRow == null ? null : new int[] {LearningEngine.intOr(inRow.get("activelearners"), 0), LearningEngine.intOr(inRow.get("metlearners"), 0),
			LearningEngine.intOr(inRow.get("percent"), 0)};
	}

	static int goal(LearningEngine engine)
	{
		return LearningEngine.sizeSetting(engine.setting("testu_area_goal"), 80, 0, 100);
	}

	static boolean on(LearningEngine engine)
	{
		return "true".equals(String.valueOf(engine.setting("testu_areacompare")).trim());
	}

	/** state.json area: this week's row of the learner's area when testu_areacompare is true, else null. */
	public static JSONObject stateFor(LearningEngine engine, MediaArchive archive, Data inUser, LearningEngine.Learner l, LocalDate inToday, int inPeerK)
	{
		if (!on(engine))
		{
			return null;
		}
		String area = areaOf(inUser, l);
		Data row = (Data) archive.getSearcher("areaweek").searchById(area + "_" + weekStart(inToday));
		return forState(rowOf(row), row == null ? null : row.get("arealabel"), goal(engine), inPeerK);
	}

	/**
	 * The area badge (call 5): testu_areacompare on, the previous week's row of the learner's area visible (PEER_K others) with
	 * percent >= goal, and the learner met every non-skipped day of that week (sin.done = the learner's whole history).
	 */
	public static boolean earnedArea(LearningEngine engine, MediaArchive archive, Data inUser, LearningEngine.Learner l, StreakCalc.In sin, int inPeerK)
	{
		int goal = goal(engine);
		if (!on(engine) || goal <= 0)
		{
			return false;
		}
		LocalDate prev = sin.today.with(DayOfWeek.MONDAY).minusWeeks(1);
		Data row = (Data) archive.getSearcher("areaweek").searchById(areaOf(inUser, l) + "_" + prev);
		int[] r = rowOf(row);
		return r != null && r[0] - 1 >= inPeerK && r[2] >= goal && metDays(sin, prev, prev.plusDays(6));
	}

	/** Same population as every other peer/analytics number: no agent (id or role), disabled or internal account. */
	public static boolean countsInArea(String inId, Data inUser)
	{
		return !"agent".equals(inUser.get("role")) && TestUAnalyticsModule.countsAsPerson(inId, inUser);
	}

	/** Saves this week's areaweek row per area for every active learner. Run by computemastery when testu_areacompare is true. */
	public static void recomputeWeek(MediaArchive archive, Date inNow)
	{
		LearningEngine engine = new LearningEngine(archive);
		java.time.ZoneId zone = (java.time.ZoneId) engine.orgZone()[0];
		LocalDate today = LearningEngine.challengeDate(inNow, zone);
		LocalDate monday = today.with(DayOfWeek.MONDAY);
		Date from = new Date(inNow.getTime() - 30L * 24 * 3600 * 1000);
		Set<String> active = new java.util.LinkedHashSet<>();
		HitTracker hits = archive.query("tutoranswer").after("datecreated", from).search();
		hits.enableBulkOperations();
		for (Object o : hits)
		{
			String u = ((Data) o).get("user");
			if (u != null && !u.isEmpty())
			{
				active.add(u);
			}
		}
		Map<String, Map<String, Boolean>> byArea = new LinkedHashMap<>();
		Map<String, String> labels = new HashMap<>();
		for (String uid : active)
		{
			Data u = (Data) archive.getSearcher("user").searchById(uid);
			if (u == null || !countsInArea(uid, u))
			{
				continue;
			}
			String area = areaOf(u, null);
			if (!labels.containsKey(area))
			{
				Data role = "org".equals(area) ? null : archive.getCachedData("jobrole", area);
				labels.put(area, role == null || role.getName() == null ? "Tu organización" : role.getName());
			}
			StreakCalc.In in = TestULearningModule.skipInput(engine, archive, uid, today);
			in.done.addAll(TestULearningModule.finishedChallenges(engine, archive, uid, today.plusDays(1), monday, null).keySet());
			byArea.computeIfAbsent(area, k -> new LinkedHashMap<>()).put(uid, metDays(in, monday, judgeEnd(in)));
		}
		Searcher s = archive.getSearcher("areaweek");
		synchronized (LearningEngine.WRITE_LOCK)
		{
			for (Map.Entry<String, Map<String, Boolean>> e : byArea.entrySet())
			{
				int[] r = weekPercent(e.getValue());
				String id = e.getKey() + "_" + monday;
				Data d = (Data) s.searchById(id);
				if (d == null)
				{
					d = s.createNewData();
					d.setId(id);
				}
				d.setValue("area", e.getKey());
				d.setValue("arealabel", labels.get(e.getKey()));
				d.setValue("weekstart", monday.toString());
				d.setValue("activelearners", r[0]);
				d.setValue("metlearners", r[1]);
				d.setValue("percent", r[2]);
				s.saveData(d, null);
			}
		}
	}
}
