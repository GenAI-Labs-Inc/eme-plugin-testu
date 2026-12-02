package tech.genailabs.tutor;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.entermediadb.asset.MediaArchive;
import org.json.simple.JSONObject;
import org.openedit.Data;
import org.openedit.data.Searcher;
import org.openedit.hittracker.HitTracker;

/**
 * The daily supervisor digest (catalog event upkeepdigest, every 15 min): the first run at or after HOUR (07:00) org-local each
 * day emails every supervisor the learners of their Unidad (user.team's manager, no walk-up) who newly reached upkeep "action".
 * An action row persists for days, so each is emailed once: upkeepalert rows, id <user>_<topic>_<returnday|none>_<reason>, hold
 * emailedat (a new reason or return day is a new alert). One email per supervisor and day: a dailychallengeemail row with id
 * <supervisor>_<yyyyMMdd>_upkeep is saved before the send, like WeeklySummaryEmail. Answers only, never tutor chat content.
 * Off when the org sets alerts=off or notify!=email. Copy: docs/copy/preparacion-supervisor.es.md.
 */
public class SupervisorDigest
{
	private static final Log log = LogFactory.getLog(SupervisorDigest.class);

	/** Master switch setting and (+ "_only") allowlist setting; no role permission, being a team manager is the gate. */
	public static final String PERMISSION = "testu_upkeepdigest";

	/** First hour (org-local) the day's digest may go. */
	public static final int HOUR = 7;

	/** An "Acción" row of one learner and topic. teamid / team (name) are the learner's Unidad, null = none. */
	public static class Row
	{
		public final String id, user, topicid, reason, returnday;
		public String name, topicname, teamid, team;

		public Row(String inId, String inUser, String inName, String inTopicid, String inTopicname, String inReason, String inReturnday)
		{
			id = inId;
			user = inUser;
			name = inName;
			topicid = inTopicid;
			topicname = inTopicname;
			reason = inReason;
			returnday = inReturnday;
		}
	}

	final TestULearningModule module;
	final MediaArchive archive;
	final WeeklySummaryEmail weekly; // sendOnce, teams() and adminUrl(): the same plumbing as the weekly email
	final ZoneId orgzone;

	public SupervisorDigest(TestULearningModule inModule, MediaArchive inArchive)
	{
		module = inModule;
		archive = inArchive;
		weekly = new WeeklySummaryEmail(inModule, inArchive);
		orgzone = weekly.orgzone;
	}

	// ---------------------------------------------------------------- pure

	public static String alertId(String inUser, String inTopicid, String inReturnday, String inReason)
	{
		return inUser + "_" + inTopicid + "_" + (inReturnday == null || inReturnday.isEmpty() ? "none" : inReturnday) + "_" + inReason;
	}

	/** The action rows of TestUAnalyticsModule.upkeepRows' output (review rows dropped), with their alert ids and Unidad. */
	public static List<Row> toRows(List<JSONObject> inUpkeepRows)
	{
		List<Row> out = new ArrayList<>();
		for (JSONObject j : inUpkeepRows)
		{
			if (!"action".equals(j.get("upkeep")))
			{
				continue;
			}
			String user = (String) j.get("user"), topic = (String) j.get("topicid"), ret = (String) j.get("returnday"), reason = (String) j.get("upkeepreason");
			Row r = new Row(alertId(user, topic, ret, reason), user, (String) j.get("name"), topic, (String) j.get("topicname"), reason, ret);
			r.teamid = (String) j.get("teamid");
			r.team = (String) j.get("team");
			out.add(r);
		}
		return out;
	}

	/**
	 * supervisor -> the rows not yet emailed. Excluded: ids in inEmailedIds, a learner with no Unidad, a Unidad with a blank or
	 * missing manager, and a manager's own row (supervisor == learner). inUserTeam: user -> team id; inTeamManager: team id -> manager.
	 */
	public static Map<String, List<Row>> select(List<Row> inAction, Map<String, String> inUserTeam, Map<String, String> inTeamManager, Set<String> inEmailedIds)
	{
		Map<String, List<Row>> out = new LinkedHashMap<>();
		for (Row r : inAction)
		{
			String team = inUserTeam.get(r.user);
			String sup = team == null ? null : inTeamManager.get(team);
			if (inEmailedIds.contains(r.id) || sup == null || sup.trim().isEmpty() || sup.equals(r.user))
			{
				continue;
			}
			out.computeIfAbsent(sup, k -> new ArrayList<>()).add(r);
		}
		return out;
	}

	/** The org-local day key yyyyMMdd once inNow is at or after HOUR there; otherwise null. */
	public static String dueDay(ZoneId inZone, Instant inNow)
	{
		ZonedDateTime t = inNow.atZone(inZone);
		return t.getHour() < HOUR ? null : t.toLocalDate().format(DateTimeFormatter.BASIC_ISO_DATE);
	}

	/** Same words as the console's attentionReason (admin_attention.dart); inGraceDays = testu_readiness_graceday. */
	static String motive(String inReason, int inGraceDays)
	{
		if ("a".equals(inReason))
			return "Respuestas incorrectas desde su regreso";
		if ("b".equals(inReason))
			return inGraceDays == 0 ? "No hizo el repaso el día que volvió" : inGraceDays == 1 ? "No hizo el repaso a 1 día de volver" : "No hizo el repaso a " + inGraceDays + " días de volver";
		if ("c".equals(inReason))
			return "Respuesta segura pero incorrecta en tema crítico";
		if ("d".equals(inReason))
			return "Necesita repaso y su turno empieza mañana";
		return "Necesita repaso";
	}

	/**
	 * {subject, html} of the digest for inRows, in the TestU email shell; copy verbatim from the approved prototype
	 * (docs/prototypes/forgetting/gen_con.py "correo"), singular when one person (rows are counted as people: one learner can have several topics).
	 * inGivenName "" = no name. Spanish only. Pure.
	 */
	public static String[] content(String inGivenName, List<Row> inRows, String inTutor, String inAvatar, String inLink, int inGraceDays)
	{
		Set<String> people = new HashSet<>();
		for (Row r : inRows)
		{
			people.add(r.user);
		}
		int n = people.size();
		Set<String> units = new LinkedHashSet<>();
		for (Row r : inRows)
		{
			if (r.team != null && !r.team.isEmpty())
			{
				units.add(r.team);
			}
		}
		String unitNames = units.isEmpty() ? "tu Unidad" : String.join(", ", units);
		boolean one = n == 1, manyUnits = units.size() > 1;
		String subject = one ? "1 persona de " + unitNames + " requiere acción" : n + " personas de " + unitNames + " requieren acción";
		String heading = one ? "1 persona requiere acción hoy" : n + " personas requieren acción hoy";
		StringBuilder in = new StringBuilder();
		in.append(WeeklySummaryEmail.p(inGivenName == null || inGivenName.isEmpty() ? "Hola:" : "Hola, " + inGivenName + ":"));
		String unit = manyUnits ? "tus Unidades" : "tu Unidad";
		in.append(WeeklySummaryEmail.p(one
				? "Esta persona de " + unit + " volvió de su descanso y sus respuestas muestran que olvidó algo importante, o no hizo su repaso."
				: "Estas personas de " + unit + " volvieron de su descanso y sus respuestas muestran que olvidaron algo importante, o no hicieron su repaso."));
		in.append("<div style=\"margin:4px 0 20px\">");
		for (Row r : inRows)
		{
			in.append("<div style=\"padding:12px 0;border-top:1px solid #222227\">")
					.append("<div style=\"" + TestULearningModule.SANS + "font-weight:600;font-size:15px;color:#ECEBE7\">").append(TestULearningModule.esc(String.valueOf(r.name))).append("</div>")
					.append("<div style=\"" + TestULearningModule.SANS + "font-size:14px;color:#D6D4D0;margin-top:2px\">").append(TestULearningModule.esc(String.valueOf(r.topicname))).append("</div>")
					.append("<div style=\"" + TestULearningModule.SANS + "font-size:13px;color:#8B8F98;margin-top:2px\">").append(TestULearningModule.esc(motive(r.reason, inGraceDays))).append("</div></div>");
		}
		in.append("</div>");
		in.append(WeeklySummaryEmail.button(inLink, "Ver en la consola"));
		String closing = "Una conversación corta suele bastar. " + inTutor + (one ? " ya le preparó el repaso." : " ya les preparó el repaso.");
		String foot = "Recibes este correo porque eres responsable de " + (manyUnits ? "las Unidades " : "la Unidad ") + unitNames + " en TestU. Solo incluye respuestas, nunca conversaciones con "
				+ inTutor + ". Tu empresa lo activa en Consola › Preparación.";
		return new String[] {subject, TestULearningModule.emailShell(false, subject, heading, inTutor, inAvatar, "PREPARACIÓN DEL EQUIPO", heading, in.toString(), closing, foot)};
	}

	// ---------------------------------------------------------------- job

	/** The org switch/allowlist (and, with inEmail, that address's turn); the role is replaced by being a manager, so the permission check is satisfied here. */
	boolean mayReceive(String inEmail)
	{
		return TestULearningModule.mayReceive(archive.getCatalogSettingValue(PERMISSION), archive.getCatalogSettingValue(PERMISSION + "_only"), inEmail,
				Collections.singleton(PERMISSION), PERMISSION);
	}

	/** The org's settings allow the email at all: alerts not off and notify=email. */
	static boolean enabled(Forgetting.Settings inSettings)
	{
		return !"off".equals(inSettings.alerts) && "email".equals(inSettings.notify);
	}

	/** Every current action row of every enabled learner of the org (the upkeep.json computation, not requester-scoped). */
	List<Row> actionRows()
	{
		List<Data> users = new ArrayList<>();
		HitTracker hits = archive.query("user").all().search();
		hits.enableBulkOperations();
		for (Object o : hits)
		{
			Data u = (Data) o;
			if (TestUAnalyticsModule.countsAsPerson(u.getId(), u))
			{
				users.add(u);
			}
		}
		TestUAnalyticsModule analytics = (TestUAnalyticsModule) module.getModuleManager().getBean("TestUAnalyticsModule");
		return toRows(analytics.upkeepRows(archive, users, weekly.teams(), new Date(), new Forgetting.Settings[1]));
	}

	/** select over the org's Unidades; inRows must come from actionRows. */
	Map<String, List<Row>> select(List<Row> inRows, Set<String> inEmailedIds)
	{
		Map<String, String> userTeam = new HashMap<>(), manager = new HashMap<>();
		for (Row r : inRows)
		{
			if (r.teamid != null)
			{
				userTeam.put(r.user, r.teamid);
				Data t = weekly.teams().get(r.teamid);
				manager.put(r.teamid, t == null ? null : t.get("manager"));
			}
		}
		return select(inRows, userTeam, manager, inEmailedIds);
	}

	/** {subject, html, link, fromname, inline image or null} for inSupervisor. */
	Object[] mail(Data inSupervisor, List<Row> inRows)
	{
		String learnurl = TestULearningModule.learnUrl(archive);
		Data persona = TestULearningModule.persona(archive);
		String tutor = persona == null || persona.getName() == null ? "TestU" : persona.getName();
		Object[] avatar = module.avatarRef(archive, persona, learnurl);
		String link = weekly.adminUrl(learnurl) + "#/attention?src=email&campaign=upkeepdigest";
		String[] m = content(TestULearningModule.givenName(inSupervisor.get("firstName")), inRows, tutor, (String) avatar[0], link, weekly.engine.forgetting().graceDays);
		return new Object[] {m[0], m[1], link, tutor, avatar[1]};
	}

	/** Emails today's new action rows to their supervisors; returns the number of emails sent. */
	public int run()
	{
		Instant now = Instant.now();
		String day = dueDay(orgzone, now);
		if (day == null || !mayReceive(null))
		{
			return 0;
		}
		if (TestULearningModule.learnUrl(archive) == null)
		{
			log.error("testu upkeepdigest: set catalog setting testu_learnurl (or siteroot); nothing sent");
			return 0;
		}
		if (!enabled(weekly.engine.forgetting()))
		{
			return 0;
		}
		Searcher sent = archive.getSearcher("dailychallengeemail");
		String scanned = "upkeepscan_" + day; // the day's one pass: the first run after HOUR does the work, the rest of the day's runs skip it
		if (sent.searchById(scanned) != null)
		{
			return 0;
		}
		List<Row> rows = actionRows();
		Searcher alerts = archive.getSearcher("upkeepalert");
		Set<String> emailed = new HashSet<>();
		Map<String, Data> alertOf = new HashMap<>(); // the rows saved or found here, so marking emailedat never re-reads one
		for (Row r : rows)
		{
			Data a = (Data) alerts.searchById(r.id);
			if (a == null)
			{
				Data t = r.teamid == null ? null : weekly.teams().get(r.teamid);
				a = alerts.createNewData();
				a.setId(r.id);
				a.setValue("user", r.user);
				a.setValue("topic", r.topicid);
				a.setValue("upkeepreason", r.reason);
				a.setValue("returnday", r.returnday);
				a.setValue("team", r.teamid);
				a.setValue("supervisor", t == null ? null : t.get("manager"));
				a.setValue("firstseen", new Date());
				alerts.saveData(a, null);
			}
			else if (a.getValue("emailedat") != null)
			{
				emailed.add(r.id);
			}
			alertOf.put(r.id, a);
		}
		int n = 0;
		for (Map.Entry<String, List<Row>> e : select(rows, emailed).entrySet())
		{
			Data sup = (Data) archive.getSearcher("user").searchById(e.getKey());
			String email = sup == null ? null : sup.get("email");
			if (email == null || email.trim().isEmpty() || !TestUAnalyticsModule.countsAsPerson(sup.getId(), sup) || !mayReceive(email))
			{
				continue;
			}
			if (weekly.sendOnce("upkeepdigest", sent, sup.getId() + "_" + day + "_upkeep", sup, orgzone, now, () -> mail(sup, e.getValue())))
			{
				n++;
				for (Row r : e.getValue())
				{
					Data a = alertOf.get(r.id);
					a.setValue("emailedat", new Date());
					alerts.saveData(a, null);
				}
			}
		}
		Data mark = sent.createNewData();
		mark.setId(scanned);
		mark.setValue("localdate", day);
		mark.setValue("timezone", orgzone.getId());
		mark.setValue("sentat", new Date());
		mark.setValue("status", "scanned");
		sent.saveData(mark, null);
		return n;
	}
}
