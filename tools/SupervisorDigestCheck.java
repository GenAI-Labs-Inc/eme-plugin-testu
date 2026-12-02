import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.simple.JSONObject;
import tech.genailabs.tutor.SupervisorDigest;
import tech.genailabs.tutor.SupervisorDigest.Row;

/**
 * Pure checks of the daily supervisor digest (no server): who gets which new "Acción" rows (never twice, never their own, never a
 * Unidad without manager), the alert id, the 07:00 org-local gate, the action filter and the Spanish copy. Run: sh tools/wcheck.sh SupervisorDigestCheck
 * With a dir argument, also writes the email previews there.
 */
public class SupervisorDigestCheck
{
	static int failures = 0;

	public static void main(String[] args) throws java.io.IOException
	{
		Map<String, String> team = new HashMap<>();
		team.put("ana", "mant");
		team.put("luis", "mant");
		team.put("rosa", "mant"); // the manager, listed in her own Unidad
		team.put("pepe", "ops");
		team.put("juan", "sinjefe");
		Map<String, String> manager = new HashMap<>();
		manager.put("mant", "rosa");
		manager.put("ops", "carlos");
		manager.put("sinjefe", " ");
		Set<String> none = new HashSet<>();

		Row ana = row("ana", "t1", "2026-11-26", "c");
		Row luis = row("luis", "t2", "2026-11-27", "b");
		Row rosa = row("rosa", "t1", "2026-11-26", "a");
		Row pepe = row("pepe", "t3", null, "d");
		Row juan = row("juan", "t1", "2026-11-26", "a");
		Row nobody = row("nobody", "t1", "2026-11-26", "a");

		Map<String, List<Row>> r = SupervisorDigest.select(List.of(ana, luis, rosa, pepe, juan, nobody), team, manager, none);
		ok("two learners in one Unidad -> one entry with 2 rows", r.get("rosa") != null && r.get("rosa").size() == 2, String.valueOf(r.keySet()));
		ok("another Unidad -> its own supervisor", r.get("carlos") != null && r.get("carlos").size() == 1, "");
		ok("a supervisor never receives their own row", r.get("rosa").stream().noneMatch(x -> x.user.equals("rosa")), "");
		ok("blank manager -> no entry", r.size() == 2, String.valueOf(r.keySet()));
		ok("learner with no team -> no entry", r.values().stream().flatMap(List::stream).noneMatch(x -> x.user.equals("nobody")), "");

		Set<String> emailed = new HashSet<>();
		emailed.add(ana.id);
		Map<String, List<Row>> r2 = SupervisorDigest.select(List.of(ana, luis), team, manager, emailed);
		ok("a row already emailed is excluded", r2.get("rosa").size() == 1 && r2.get("rosa").get(0).user.equals("luis"), String.valueOf(r2));
		ok("everything emailed -> empty", SupervisorDigest.select(List.of(ana), team, manager, emailed).isEmpty(), "");

		Row anaB = row("ana", "t1", "2026-11-26", "b"); // same user/topic/returnday, reason changed c -> b
		ok("a new reason is a new alert id", !anaB.id.equals(ana.id), anaB.id);
		ok("same user/topic/returnday with a new reason is included", SupervisorDigest.select(List.of(anaB), team, manager, emailed).get("rosa").size() == 1, "");
		ok("alert id", "ana_t1_2026-11-26_c".equals(ana.id) && "pepe_t3_none_d".equals(pepe.id), ana.id + " " + pepe.id);

		// toRows keeps only action rows
		List<JSONObject> js = new ArrayList<>();
		js.add(json("ana", "t1", "action", "c", "2026-11-26", "mant", "Mantenimiento"));
		js.add(json("luis", "t2", "review", "freshness", "2026-11-27", "mant", "Mantenimiento"));
		js.add(json("pepe", "t3", "action", "d", null, null, null));
		List<Row> rows = SupervisorDigest.toRows(js);
		ok("toRows drops review rows", rows.size() == 2 && rows.get(0).id.equals("ana_t1_2026-11-26_c") && rows.get(1).id.equals("pepe_t3_none_d"), String.valueOf(rows.size()));
		ok("toRows carries Unidad", "mant".equals(rows.get(0).teamid) && "Mantenimiento".equals(rows.get(0).team) && rows.get(1).teamid == null, "");

		// 07:00 org-local gate (Lima = UTC-5)
		ZoneId lima = ZoneId.of("America/Lima");
		ok("06:59 Lima is not due", SupervisorDigest.dueDay(lima, Instant.parse("2026-12-02T11:59:00Z")) == null, "");
		ok("07:00 Lima is due, key is the org-local day", "20261202".equals(SupervisorDigest.dueDay(lima, Instant.parse("2026-12-02T12:00:00Z"))), "");
		ok("15:30 Lima is still due that day", "20261202".equals(SupervisorDigest.dueDay(lima, Instant.parse("2026-12-02T20:30:00Z"))), "");
		ok("02:00Z is still the previous org-local day", "20261202".equals(SupervisorDigest.dueDay(lima, Instant.parse("2026-12-03T02:00:00Z"))), "");
		ok("next org-local morning is a new day key", "20261203".equals(SupervisorDigest.dueDay(lima, Instant.parse("2026-12-03T12:00:00Z"))), "");

		// copy
		List<Row> three = new ArrayList<>(List.of(ana, luis, row("hugo", "t4", "2026-11-28", "a")));
		for (Row x : three)
		{
			x.team = "Mantenimiento";
			x.name = "Operador " + x.user.toUpperCase();
		}
		String[] m = SupervisorDigest.content("Rosa", three, "IRIS", null, "https://x/admin/#/attention", 2);
		ok("subject plural", "3 personas de Mantenimiento requieren acción".equals(m[0]), m[0]);
		ok("heading plural", m[1].contains("3 personas requieren acción hoy"), "");
		ok("greeting", m[1].contains("Hola, Rosa:"), "");
		ok("body plural", m[1].contains("Estas personas de tu Unidad volvieron de su descanso y sus respuestas muestran que olvidaron algo importante, o no hicieron su repaso."), "");
		ok("CTA label and link", m[1].contains("Ver en la consola") && m[1].contains("href=\"https://x/admin/#/attention\""), "");
		ok("closing and tutor name from the arg", m[1].contains("Una conversación corta suele bastar. IRIS ya les preparó el repaso.") && m[1].contains("PREPARACIÓN DEL EQUIPO"), "");
		ok("footer", m[1].contains("Recibes este correo porque eres responsable de la Unidad Mantenimiento en TestU. Solo incluye respuestas, nunca conversaciones con IRIS. Tu empresa lo activa en Consola › Preparación."), "");
		ok("reason copy per row", m[1].contains("Respuesta segura pero incorrecta en tema crítico") && m[1].contains("No hizo el repaso a 2 días de volver") && m[1].contains("Respuestas incorrectas desde su regreso"), "");
		String[] one = SupervisorDigest.content("", List.of(three.get(0)), "Sully", null, "https://x", 2);
		ok("subject singular", "1 persona de Mantenimiento requiere acción".equals(one[0]), one[0]);
		ok("heading singular", one[1].contains("1 persona requiere acción hoy"), "");
		ok("body singular", one[1].contains("Esta persona de tu Unidad volvió de su descanso y sus respuestas muestran que olvidó algo importante, o no hizo su repaso."), "");
		ok("no name -> plain greeting", one[1].contains("Hola:") && !one[1].contains("Hola, "), "");
		ok("tutor name is never hardcoded", one[1].contains("Sully") && !one[1].contains("IRIS"), "");
		ok("footer follows the tutor name", one[1].contains("nunca conversaciones con Sully"), "");

		// people, not rows: one learner with two action topics is 1 persona
		Row anaT2 = row("ana", "t9", "2026-11-26", "a");
		anaT2.team = "Mantenimiento";
		anaT2.name = "Operador ANA";
		String[] two = SupervisorDigest.content("Rosa", List.of(three.get(0), anaT2), "IRIS", null, "https://x", 2);
		ok("one person, two topics: subject singular", "1 persona de Mantenimiento requiere acción".equals(two[0]), two[0]);
		ok("one person, two topics: heading singular", two[1].contains("1 persona requiere acción hoy") && !two[1].contains("2 personas"), "");
		ok("one person, two topics: both topics listed", two[1].contains(">t1<") && two[1].contains(">t9<"), "");
		ok("one person, two topics: singular body", two[1].contains("Esta persona de tu Unidad volvió"), "");

		// the days in the "b" motive follow the org's grace days (console wording: 0 / 1 / n)
		Row b = row("ana", "t1", "2026-11-26", "b");
		ok("grace 0", SupervisorDigest.content("", List.of(b), "IRIS", null, "https://x", 0)[1].contains("No hizo el repaso el día que volvió"), "");
		ok("grace 1", SupervisorDigest.content("", List.of(b), "IRIS", null, "https://x", 1)[1].contains("No hizo el repaso a 1 día de volver"), "");
		ok("grace 5", SupervisorDigest.content("", List.of(b), "IRIS", null, "https://x", 5)[1].contains("No hizo el repaso a 5 días de volver") && !SupervisorDigest.content("", List.of(b), "IRIS", null, "https://x", 5)[1].contains("2 días"), "");

		if (args.length > 0)
		{
			java.nio.file.Path dir = java.nio.file.Path.of(args[0]);
			java.nio.file.Files.createDirectories(dir);
			java.nio.file.Files.writeString(dir.resolve("supervisor-digest.html"), m[1]);
		}
		System.out.println(failures == 0 ? "ALL OK" : failures + " FAILED");
		System.exit(failures == 0 ? 0 : 1);
	}

	static Row row(String inUser, String inTopic, String inReturn, String inReason)
	{
		return new Row(SupervisorDigest.alertId(inUser, inTopic, inReturn, inReason), inUser, inUser, inTopic, inTopic, inReason, inReturn);
	}

	@SuppressWarnings("unchecked")
	static JSONObject json(String inUser, String inTopic, String inUpkeep, String inReason, String inReturn, String inTeamid, String inTeam)
	{
		JSONObject o = new JSONObject();
		o.put("user", inUser);
		o.put("name", inUser);
		o.put("topicid", inTopic);
		o.put("topicname", inTopic);
		o.put("upkeep", inUpkeep);
		o.put("upkeepreason", inReason);
		o.put("returnday", inReturn);
		o.put("teamid", inTeamid);
		o.put("team", inTeam);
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
