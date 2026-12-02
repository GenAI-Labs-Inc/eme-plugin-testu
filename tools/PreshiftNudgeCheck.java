import java.time.LocalDate;
import java.util.List;
import org.json.simple.JSONObject;
import tech.genailabs.tutor.PreshiftNudge;
import tech.genailabs.tutor.StreakCalc;

/**
 * Pure checks of the pre-shift nudge (no server): the due rule (last rest/pause day, work tomorrow, hour, setting, something stale),
 * which topics it names and the email copy. Run: sh tools/wcheck.sh PreshiftNudgeCheck
 */
public class PreshiftNudgeCheck
{
	static int failures = 0;

	public static void main(String[] args)
	{
		// shift 4 on / 2 off: rest on 2026-12-03 and 12-04 (Thu, Fri), work from 12-05
		StreakCalc.In shift = in(LocalDate.of(2026, 12, 4));
		StreakCalc.Shift s = new StreakCalc.Shift();
		s.validfrom = LocalDate.of(2026, 11, 1);
		s.anchor = LocalDate.of(2026, 12, 3);
		s.on = 4;
		s.off = 2;
		shift.shifts.add(s);
		LocalDate rest2 = LocalDate.of(2026, 12, 4), rest1 = LocalDate.of(2026, 12, 3), work = LocalDate.of(2026, 12, 5);
		ok("rest today + work tomorrow + 18:00 + stale -> due", PreshiftNudge.due(shift, rest2, 18, 18, true, true), "");
		ok("after the hour -> due", PreshiftNudge.due(shift, rest2, 23, 18, true, true), "");
		ok("17:00 -> not due", !PreshiftNudge.due(shift, rest2, 17, 18, true, true), "");
		ok("all fresh -> not due", !PreshiftNudge.due(shift, rest2, 18, 18, true, false), "");
		ok("setting off -> not due", !PreshiftNudge.due(shift, rest2, 18, 18, false, true), "");
		ok("first of two rest days: tomorrow is rest too -> not due", !PreshiftNudge.due(shift, rest1, 18, 18, true, true), "");
		ok("work day -> not due", !PreshiftNudge.due(shift, work, 18, 18, true, true), "");

		// no shift, no pause: org rest days (Sat, Sun) never trigger it
		StreakCalc.In plain = in(LocalDate.of(2026, 12, 6));
		ok("no shift and no pause: Sunday + Monday work -> not due", !PreshiftNudge.due(plain, LocalDate.of(2026, 12, 6), 18, 18, true, true), "");
		StreakCalc.Shift none = new StreakCalc.Shift();
		none.validfrom = LocalDate.of(2026, 11, 1);
		none.anchor = LocalDate.of(2026, 12, 6);
		none.on = 5;
		none.off = 0; // pattern "none"
		plain.shifts.add(none);
		ok("shift 'none' counts as no shift -> not due", !PreshiftNudge.due(plain, LocalDate.of(2026, 12, 6), 18, 18, true, true), "");

		// pause 12-01..12-02 (Tue, Wed), work Thu
		StreakCalc.In paused = in(LocalDate.of(2026, 12, 2));
		StreakCalc.Pause p = new StreakCalc.Pause();
		p.from = LocalDate.of(2026, 12, 1);
		p.to = LocalDate.of(2026, 12, 2);
		paused.pauses.add(p);
		ok("last pause day + work tomorrow -> due", PreshiftNudge.due(paused, LocalDate.of(2026, 12, 2), 18, 18, true, true), "");
		ok("first pause day: tomorrow still paused -> not due", !PreshiftNudge.due(paused, LocalDate.of(2026, 12, 1), 18, 18, true, true), "");

		// topics named: freshness not al_dia on a required topic; never-answered and not-required are left out; scope critical narrows
		List<JSONObject> states = List.of(state("Seguridad", "competent", "al_dia", false), state("Izajes", "competent", "conviene_repasar", false),
			state("Espacios confinados", "expert", "necesita_repaso", true), state("Opcional", null, "necesita_repaso", false), state("Nuevo", "competent", null, false));
		List<String[]> all = PreshiftNudge.stale(states, "required");
		ok("required scope names the two stale required topics", all.size() == 2 && "Izajes".equals(all.get(0)[0]) && "Conviene repasar".equals(all.get(0)[1])
			&& "Espacios confinados".equals(all.get(1)[0]) && "Necesita repaso".equals(all.get(1)[1]), all.size() + "");
		List<String[]> crit = PreshiftNudge.stale(states, "critical");
		ok("critical scope names only the critical one", crit.size() == 1 && "Espacios confinados".equals(crit.get(0)[0]), crit.size() + "");

		// copy
		String[] m = PreshiftNudge.content("Ana", all, "Sully", null, "https://x/#/hoy");
		ok("push text verbatim", "Mañana vuelves al turno: 5 minutos para ponerte al día.".equals(PreshiftNudge.PUSH_TEXT), "");
		ok("subject", "Mañana vuelves al turno: 5 minutos para ponerte al día".equals(m[0]), m[0]);
		ok("heading", m[1].contains("Mañana vuelves al turno: 5 minutos para ponerte al día."), "");
		ok("greeting", m[1].contains("Hola, Ana:"), "");
		ok("topics with their state", m[1].contains("Izajes") && m[1].contains("Conviene repasar") && m[1].contains("Espacios confinados") && m[1].contains("Necesita repaso"), "");
		ok("fresh topic not named", !m[1].contains("Seguridad"), "");
		ok("CTA", m[1].contains("Ponerme al día") && m[1].contains("https://x/#/hoy"), "");
		ok("tutor name from the arg, never hardcoded", m[1].contains("Sully") && !m[1].contains("IRIS"), "");
		ok("no percentages or counts", !m[1].replaceAll("(?s)<[^>]*>", "").contains("%") && !m[1].matches("(?s).*\\d+ temas.*"), "");
		ok("email: address and mayReceive -> push + email", PreshiftNudge.emailAllowed("a@x.com", true), "");
		ok("email: blank or null address -> push only", !PreshiftNudge.emailAllowed(" ", true) && !PreshiftNudge.emailAllowed(null, true), "");
		ok("email: mayReceive false -> push only", !PreshiftNudge.emailAllowed("a@x.com", false), "");
		System.out.println(failures == 0 ? "ALL OK" : failures + " FAILED");
		System.exit(failures == 0 ? 0 : 1);
	}

	static StreakCalc.In in(LocalDate inToday)
	{
		StreakCalc.In in = new StreakCalc.In();
		in.today = inToday;
		return in;
	}

	@SuppressWarnings("unchecked")
	static JSONObject state(String inTitle, String inRequired, String inFreshness, boolean inCritical)
	{
		JSONObject o = new JSONObject();
		o.put("title", inTitle);
		o.put("requiredlevel", inRequired);
		o.put("freshness", inFreshness);
		o.put("critical", inCritical);
		return o;
	}

	static void ok(String inName, boolean inPass, String inDetail)
	{
		if (!inPass)
		{
			failures++;
			System.out.println("FAIL " + inName + " " + inDetail);
		}
	}
}
