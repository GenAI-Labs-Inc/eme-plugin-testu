import java.time.LocalDate;
import java.util.*;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import tech.genailabs.tutor.Badges;

/** Pure checks of Badges. Run: sh tools/wcheck.sh BadgesCheck */
public class BadgesCheck
{
	static int failures = 0;

	public static void main(String[] args)
	{
		Set<String> e = Badges.earnedNow(14, false, false, false, false, false, false, false);
		check("earnedNow14", e.containsAll(List.of("streak3", "streak7", "streak14")) && !e.contains("streak5") && !e.contains("streak30") && e.size() == 3);
		e = Badges.earnedNow(0, true, true, true, true, true, true, true);
		check("earnedNowFlags", e.equals(Set.of("first", "subtopic", "competent", "expert", "fix", "passed", "area")));

		check("idempotentEarn", Badges.toCreate(Set.of("first", "streak3"), Set.of("first")).equals(List.of("streak3")));
		check("neverDeletes", Badges.toCreate(Set.of(), Set.of("first")).isEmpty());

		Map<String, JSONObject> stored = new HashMap<>();
		stored.put("streak3", row("2026-11-01T00:00:00Z", false));
		stored.put("first", row("2026-10-01T00:00:00Z", true));
		Map<String, JSONObject> copy = new HashMap<>(stored);
		JSONArray v = Badges.view(stored, Set.of("streak3"));
		check("offHidesNotDeletes", !ids(v).contains("streak3") && ids(v).contains("first") && stored.equals(copy) && stored.containsKey("streak3"));

		stored.put("streak5", row("2026-09-01T00:00:00Z", true));
		v = Badges.view(stored, Set.of());
		JSONObject s5 = find(v, "streak5");
		check("legacyShown", s5 != null && Boolean.TRUE.equals(s5.get("earned")));
		check("legacyHiddenUnearned", find(Badges.view(new HashMap<>(), Set.of()), "streak5") == null);

		List<String> order = ids(Badges.view(stored, Set.of()));
		List<String> expect = new ArrayList<>(Badges.CATALOG);
		check("catalogOrder", order.equals(expect));
		JSONObject f = find(Badges.view(stored, Set.of()), "first");
		check("viewShape", Boolean.TRUE.equals(f.get("earned")) && f.get("earnedat").equals("2026-10-01T00:00:00Z") && Boolean.TRUE.equals(f.get("celebrated")));
		JSONObject u = find(Badges.view(stored, Set.of()), "expert");
		check("unearnedShape", Boolean.FALSE.equals(u.get("earned")) && u.get("earnedat") == null && Boolean.FALSE.equals(u.get("celebrated")));

		check("parseOff", Badges.parseOff(" first, streak3 ,,").equals(Set.of("first", "streak3")) && Badges.parseOff(null).isEmpty() && Badges.parseOff("").isEmpty());

		// legacyBest: Mon..Fri 2026-11-23..27 = 5; weekend skipped; Fri then Mon continues; a missed workday breaks
		check("legacyFiveWorkdays", Badges.legacyBest(days("2026-11-23", "2026-11-24", "2026-11-25", "2026-11-26", "2026-11-27")) == 5);
		check("legacyWeekendNeitherCountsNorBreaks", Badges.legacyBest(days("2026-11-26", "2026-11-27", "2026-11-28", "2026-11-30", "2026-12-01")) == 4);
		check("legacyGapBreaks", Badges.legacyBest(days("2026-11-23", "2026-11-24", "2026-11-26", "2026-11-27")) == 2);
		check("legacyEmpty", Badges.legacyBest(new HashSet<>()) == 0);
		check("legacyOnlyWeekend", Badges.legacyBest(days("2026-11-28", "2026-11-29")) == 0);

		LocalDate since = LocalDate.parse("2026-11-30");
		check("backfillNewLearnerOnSince", !Badges.isBackfill(true, since, since));
		check("backfillNewLearnerAfterSince", !Badges.isBackfill(true, LocalDate.parse("2026-12-02"), since));
		check("backfillNoActivity", !Badges.isBackfill(true, null, since));
		check("backfillOldLearner", Badges.isBackfill(true, LocalDate.parse("2026-11-10"), since));
		check("backfillRowsPresent", !Badges.isBackfill(false, LocalDate.parse("2026-11-10"), since));
		check("backfillNullSince", !Badges.isBackfill(true, LocalDate.parse("2026-11-10"), null));

		if (failures > 0)
		{
			System.out.println(failures + " FAILED");
			System.exit(1);
		}
		System.out.println("all ok");
	}

	static JSONObject row(String at, boolean celebrated)
	{
		JSONObject j = new JSONObject();
		j.put("earnedat", at);
		j.put("celebrated", celebrated);
		return j;
	}

	static List<String> ids(JSONArray a)
	{
		List<String> out = new ArrayList<>();
		for (Object o : a)
		{
			out.add((String) ((JSONObject) o).get("id"));
		}
		return out;
	}

	static JSONObject find(JSONArray a, String id)
	{
		for (Object o : a)
		{
			if (id.equals(((JSONObject) o).get("id")))
			{
				return (JSONObject) o;
			}
		}
		return null;
	}

	static Set<LocalDate> days(String... s)
	{
		Set<LocalDate> out = new HashSet<>();
		for (String d : s)
		{
			out.add(LocalDate.parse(d));
		}
		return out;
	}

	static void check(String name, boolean ok)
	{
		System.out.println((ok ? "ok   " : "FAIL ") + name);
		if (!ok)
		{
			failures++;
		}
	}
}
