import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntPredicate;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import tech.genailabs.tutor.Forgetting;
import tech.genailabs.tutor.LearningEngine;
import tech.genailabs.tutor.LearningEngine.Attempt;
import tech.genailabs.tutor.LearningEngine.Content;
import tech.genailabs.tutor.LearningEngine.Learner;
import tech.genailabs.tutor.LearningEngine.Question;
import tech.genailabs.tutor.LearningEngine.Section;
import tech.genailabs.tutor.LearningEngine.Topic;

/**
 * Sanity check of the forgetting-model defaults across shift patterns (spec 2026-11-30 section 3 calibration + "Left to the builder").
 * Pure: one topic of 10 competent questions, day by day, real engine calls. Prints a table; exit 1 on a failed assertion.
 * Run: sh tools/wcheck.sh ForgettingSim
 */
public class ForgettingSim
{
	// Defaults come from the engine, so tuning them there changes the sim; only the catch-up threshold is a literal (production reads
	// testu_catchup_mindays with a literal 5 default, LearningEngine ~:3386, no named constant).
	static final Forgetting.Settings DEFAULTS = Forgetting.settings(k -> null);
	static final int MARGIN = DEFAULTS.margin, COMPETENTMIN = LearningEngine.DEFAULT_THRESHOLDS[0], EXPERTMIN = LearningEngine.DEFAULT_THRESHOLDS[1];
	static final int DCMIN = LearningEngine.DC_DEFAULT_MIN, DCMAX = LearningEngine.DC_DEFAULT_MAX, CATCHUPMIN = 5, DAYS = 56, BREAK = 14;
	static final double TARGET = DEFAULTS.target;
	static final String REQUIRED = "competent";
	static final long START = LocalDate.of(2026, 12, 1).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli();
	static final long DAY = 86400000L, HOUR = 3600000L;
	static int failures = 0;

	static class Row
	{
		int day, percent, today, dc;
		boolean on;
		String freshness, bandtoday;
	}

	public static void main(String[] args)
	{
		Content c = content();
		// (a) 7 on / 7 off and (b) 14 on / 14 off: each work day they answer the dc-v1 set (all correct, confident) at 09:00; rest days none.
		List<Row> a = simulate(c, d -> d % 14 < 7, null);
		List<Row> b = simulate(c, d -> d % 28 < 14, null);
		// (c) 14 on / 14 off, one GOOD answer per question (last work day, day 13); (d) two spaced GOOD answers (days 6 and 13). Then 14 days off, return day 28.
		int ret = 13 + BREAK + 1;
		IntPredicate cdOn = d -> d <= 13 || d >= ret;
		Map<Integer, Boolean> one = new HashMap<>(), two = new HashMap<>();
		one.put(13, true);
		two.put(6, true);
		two.put(13, true);
		List<Row> cRows = simulate(c, cdOn, one.keySet(), ret + 1);
		List<Row> dRows = simulate(c, cdOn, two.keySet(), ret + 1);

		System.out.println("Forgetting model simulation: 1 topic, 10 competent questions, required level " + REQUIRED + ", margin " + MARGIN + ", retention target " + TARGET
			+ ", competentmin/expertmin " + COMPETENTMIN + "/" + EXPERTMIN + ", dc " + DCMIN + ".." + DCMAX + ", catch-up from " + CATCHUPMIN + " days away");
		System.out.println("Practising learners answer whatever dc-v1 serves (size 1 per day at the default minimum), not a fixed 3 questions.");
		System.out.println("Evaluated each day at 09:00 before that day's answers. percent = earned level, today = percenttoday (with predicted recall).");
		print("a  7 on / 7 off, dc-v1 set answered on work days (last two cycles)", a, 28, DAYS);
		print("b  14 on / 14 off, dc-v1 set answered on work days", b, 0, DAYS);
		print("c  14 on / 14 off, one GOOD answer per question on day 13, 14 days off", cRows, 12, ret + 1);
		print("d  14 on / 14 off, two spaced GOOD answers per question (days 6, 13), 14 days off", dRows, 12, ret + 1);

		System.out.println();
		System.out.println("Assertions");
		boolean aOk = true;
		for (int i = 1; i < a.size(); i++)
		{
			aOk &= "al_dia".equals(a.get(i).freshness);
		}
		ok("a stays al_dia every day (days 1.." + (DAYS - 1) + ")", aOk, firstNot(a));
		Row d28 = dRows.get(ret);
		ok("d after the 14-day break is al_dia or conviene_repasar (never a two-band drop)", "al_dia".equals(d28.freshness) || "conviene_repasar".equals(d28.freshness), d28.freshness + " percentToday " + d28.today);
		boolean sizes = true;
		for (List<Row> rows : List.of(a, b, cRows, dRows))
		{
			for (Row r : rows)
			{
				sizes &= r.dc >= DCMIN && r.dc <= DCMAX;
			}
		}
		ok("dc-v1 size within [" + DCMIN + ", " + DCMAX + "] every day", sizes, "");
		Row c28 = cRows.get(ret);
		System.out.println("c (14x14, one answer each): " + c28.freshness + " on return (day " + ret + ", " + (ret - 13) + " days after the answers, percentToday " + c28.today + " vs earned " + c28.percent + "; spec §3 expects conviene_repasar)");
		Row c27 = cRows.get(ret - 1);
		System.out.println("c on day " + c27.day + " (exactly 14 days after the answers): " + c27.freshness + ", percentToday " + c27.today);
		System.out.println("d (14x14, two spaced answers each): " + d28.freshness + " on return, percentToday " + d28.today + ", bandtoday " + d28.bandtoday + " (earned band expert)");
		if (failures > 0)
		{
			System.out.println("ForgettingSim: " + failures + " FAILED");
			System.exit(1);
		}
		System.out.println("ForgettingSim: all ok");
	}

	static List<Row> simulate(Content c, IntPredicate inOn, java.util.Set<Integer> inScripted)
	{
		return simulate(c, inOn, inScripted, DAYS);
	}

	/** inScripted null = answer the dc-v1 set on work days; else answer every question (GOOD) on exactly those days. */
	static List<Row> simulate(Content c, IntPredicate inOn, java.util.Set<Integer> inScripted, int inDays)
	{
		Topic t = c.topics.get("t1");
		Map<String, Boolean> req = new HashMap<>();
		req.put("t1", true);
		List<Attempt> attempts = new ArrayList<>();
		List<Row> rows = new ArrayList<>();
		int away = 0; // consecutive days without an answer before today
		for (int day = 0; day < inDays; day++)
		{
			Date now = new Date(START + day * DAY + 9 * HOUR);
			Learner l = LearningEngine.learner("sim", attempts);
			LearningEngine.annotate(c, l, now);
			Row r = new Row();
			r.day = day;
			r.on = inOn.test(day);
			r.percent = LearningEngine.percent(t.questions, l);
			r.today = LearningEngine.percentToday(t.questions, l);
			String band = LearningEngine.mastery(t.questions, l, COMPETENTMIN, EXPERTMIN).band;
			r.bandtoday = band == null ? null : r.today >= EXPERTMIN ? "expert" : r.today >= COMPETENTMIN ? "competent" : "beginner"; // same rule as LearningEngine.putToday
			r.freshness = Forgetting.freshness(l.latest.isEmpty() ? null : r.today, band, REQUIRED, COMPETENTMIN, EXPERTMIN, MARGIN);
			JSONObject dc = LearningEngine.buildDailyChallenge(c, l, now, req, false, DCMIN, DCMAX, null, away, CATCHUPMIN, TARGET);
			JSONArray items = (JSONArray) dc.get("items");
			r.dc = items.size();
			rows.add(r);
			boolean answered = false;
			if (inScripted == null ? r.on : inScripted.contains(day))
			{
				List<String> ids = new ArrayList<>();
				if (inScripted == null)
				{
					for (Object o : items)
					{
						ids.add((String) ((JSONObject) o).get("questionid"));
					}
				}
				else
				{
					for (Question q : t.questions)
					{
						ids.add(q.id);
					}
				}
				int i = 0;
				for (String id : ids)
				{
					Attempt at = new Attempt();
					at.questionid = id;
					at.mode = "dailychallenge";
					at.correct = true;
					at.confidence = "confident";
					at.at = new Date(now.getTime() + (i++) * 60000L);
					attempts.add(at);
					answered = true;
				}
			}
			away = answered ? 0 : away + 1;
		}
		return rows;
	}

	static void print(String title, List<Row> rows, int from, int to)
	{
		System.out.println();
		System.out.println("== " + title);
		System.out.println("day  date        on/off  percent  today  freshness         dc");
		for (int i = from; i < Math.min(to, rows.size()); i++)
		{
			Row r = rows.get(i);
			System.out.println(String.format("%-4d %s  %-6s  %-7d  %-5d  %-16s  %d", r.day, LocalDate.ofEpochDay((START / DAY) + r.day), r.on ? "on" : "off", r.percent, r.today, r.freshness, r.dc));
		}
	}

	static String firstNot(List<Row> rows)
	{
		for (int i = 1; i < rows.size(); i++)
		{
			if (!"al_dia".equals(rows.get(i).freshness))
			{
				return "day " + i + " " + rows.get(i).freshness + " today " + rows.get(i).today;
			}
		}
		return "";
	}

	static Content content()
	{
		Content c = new Content();
		Topic topic = new Topic();
		topic.id = "t1";
		topic.competentmin = COMPETENTMIN;
		topic.expertmin = EXPERTMIN;
		Section s = new Section();
		s.id = "s1";
		s.topicid = topic.id;
		for (int i = 1; i <= 10; i++)
		{
			Question q = new Question();
			q.id = "t1q" + i;
			q.componentid = "c" + q.id;
			q.sectionid = s.id;
			q.topicid = topic.id;
			q.difficulty = "competent";
			q.weight = 1;
			q.position = i;
			s.questions.add(q);
			topic.questions.add(q);
			c.questions.put(q.id, q);
		}
		topic.sections.add(s);
		c.topics.put(topic.id, topic);
		c.sections.put(s.id, s);
		return c;
	}

	static void ok(String name, boolean pass, Object detail)
	{
		System.out.println((pass ? "ok   " : "FAIL ") + name + (pass || "".equals(detail) ? "" : "  [" + detail + "]"));
		if (!pass)
		{
			failures++;
		}
	}
}
