package tech.genailabs.tutor;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.entermediadb.asset.MediaArchive;
import org.json.simple.JSONObject;
import org.openedit.Data;
import org.openedit.data.Searcher;
import org.openedit.hittracker.HitTracker;

/**
 * The pre-shift nudge (catalog event preshiftnudge, every 15 min): on a learner's last rest or pause day, from the org's hour
 * (testu_preshift_hour, learner-local) on, a push and an email "Mañana vuelves al turno" when a topic of their post is
 * conviene_repasar or necesita_repaso. One per learner and day: a dailychallengeemail row <user>_<yyyyMMdd>_preshift is saved
 * before sending and covers both. Push and email are gated by the Daily Challenge email's mayReceive (the same gate as missionNudges; a learner without an address passes it), the email also by an address; off when testu_preshift_nudge is off (independent
 * of the supervisor alerts). The push names no topics; the email does. Answers only, never tutor chat. Copy: docs/copy/preparacion-supervisor.es.md.
 */
public class PreshiftNudge
{
	private static final Log log = LogFactory.getLog(PreshiftNudge.class);

	public static final String PUSH_TEXT = "Mañana vuelves al turno: 5 minutos para ponerte al día.";

	final TestULearningModule module;
	final MediaArchive archive;
	final WeeklySummaryEmail weekly; // sendOnce, engine and orgzone: the same plumbing as the other emails

	public PreshiftNudge(TestULearningModule inModule, MediaArchive inArchive)
	{
		module = inModule;
		archive = inArchive;
		weekly = new WeeklySummaryEmail(inModule, inArchive);
	}

	// ---------------------------------------------------------------- pure

	/**
	 * True when the nudge is due: the setting is on, it is inHour or later, something is stale, today is a shift-rest or pause day
	 * and tomorrow is neither. A learner with no shift and no pause covering today never is (an org rest day is not a break).
	 */
	public static boolean due(StreakCalc.In inIn, LocalDate inToday, int inHourNow, int inHour, boolean inOn, boolean inAnyNotFresh)
	{
		String today = StreakCalc.skipKind(inIn, inToday);
		return inOn && inAnyNotFresh && inHourNow >= inHour && ("paused".equals(today) || "shiftrest".equals(today))
				&& StreakCalc.skipKind(inIn, inToday.plusDays(1)) == null;
	}

	/** Both the push and the email are gated by the Daily Challenge email's mayReceive (as missionNudges does); the email also needs an address. */
	public static boolean emailAllowed(String inEmail)
	{
		return inEmail != null && !inEmail.trim().isEmpty();
	}

	/** {title, state label} of the topics of inStates (engine.topicState) required for the learner whose freshness is not al_dia; scope "critical" keeps the critical ones. */
	public static List<String[]> stale(Collection<JSONObject> inStates, String inScope)
	{
		List<String[]> out = new ArrayList<>();
		for (JSONObject st : inStates)
		{
			String f = (String) st.get("freshness");
			if (st.get("requiredlevel") == null || (!"conviene_repasar".equals(f) && !"necesita_repaso".equals(f)) || ("critical".equals(inScope) && !Boolean.TRUE.equals(st.get("critical"))))
			{
				continue;
			}
			out.add(new String[] {String.valueOf(st.get("title")), "necesita_repaso".equals(f) ? "Necesita repaso" : "Conviene repasar"});
		}
		return out;
	}

	/**
	 * {subject, html} of the nudge email for inTopics ({title, label}) in the TestU email shell. No prototype screen: copy follows the
	 * push and the supervisor email. Spanish only (shortcut: the push text is Spanish only too; add L(en, es) with the learner's language when an English org needs it). Pure.
	 */
	public static String[] content(String inGivenName, List<String[]> inTopics, String inTutor, String inAvatar, String inLink)
	{
		String subject = PUSH_TEXT.substring(0, PUSH_TEXT.length() - 1);
		StringBuilder in = new StringBuilder();
		in.append(WeeklySummaryEmail.p(inGivenName == null || inGivenName.isEmpty() ? "Hola:" : "Hola, " + inGivenName + ":"));
		in.append(WeeklySummaryEmail.p(inTopics.size() == 1 ? "Este tema de tu puesto conviene repasarlo antes de volver:" : "Estos temas de tu puesto conviene repasarlos antes de volver:"));
		in.append("<div style=\"margin:4px 0 8px\">");
		for (String[] t : inTopics)
		{
			in.append("<div style=\"padding:12px 0;border-top:1px solid #222227\">")
					.append("<div style=\"" + TestULearningModule.SANS + "font-weight:600;font-size:15px;color:#ECEBE7\">").append(TestULearningModule.esc(t[0])).append("</div>")
					.append("<div style=\"" + TestULearningModule.SANS + "font-size:13px;color:#8B8F98;margin-top:2px\">").append(TestULearningModule.esc(t[1])).append("</div></div>");
		}
		in.append("</div>");
		in.append(WeeklySummaryEmail.button(inLink, "Ponerme al día"));
		String foot = "Recibes este correo porque mañana vuelves al turno y tienes temas de tu puesto por repasar. Tu empresa lo activa en TestU.";
		return new String[] {subject, TestULearningModule.emailShell(false, subject, PUSH_TEXT, inTutor, inAvatar, "ANTES DEL TURNO", PUSH_TEXT, in.toString(),
				"Cinco minutos hoy y mañana arrancas con ventaja.", foot)};
	}

	// ---------------------------------------------------------------- job

	/** Pushes and emails every nudge due now; returns the number of learners nudged. */
	public int run()
	{
		Forgetting.Settings fs = weekly.engine.forgetting();
		if (!fs.preshift)
		{
			return 0;
		}
		String learnurl = TestULearningModule.learnUrl(archive);
		if (learnurl == null)
		{
			log.error("testu preshiftnudge: set catalog setting testu_learnurl (or siteroot); nothing sent");
			return 0;
		}
		Instant now = Instant.now();
		Searcher sent = archive.getSearcher("dailychallengeemail");
		HitTracker users = archive.query("user").all().search();
		users.enableBulkOperations();
		int n = 0;
		for (Object hit : users)
		{
			Data u = (Data) hit;
			try
			{
				if (!TestUAnalyticsModule.countsAsPerson(u.getId(), u))
				{
					continue;
				}
				ZoneId zone = TestULearningModule.zoneOf(module.userZone(archive, u.getId()), weekly.orgzone);
				ZonedDateTime local = now.atZone(zone);
				String key = u.getId() + "_" + local.toLocalDate().format(DateTimeFormatter.BASIC_ISO_DATE) + "_preshift";
				// cheap gates first: the hour, the dedupe row, the calendar; the content load only for a learner whose calendar says so
				if (local.getHour() < fs.preshiftHour || sent.searchById(key) != null)
				{
					continue;
				}
				StreakCalc.In sin = TestULearningModule.skipInput(weekly.engine, archive, u.getId(), local.toLocalDate());
				if (!due(sin, local.toLocalDate(), local.getHour(), fs.preshiftHour, true, true))
				{
					continue;
				}
				if (!module.mayReceive(archive, u)) // the org's notification gate, for the push and the email alike
				{
					continue;
				}
				Object[] loaded = module.loadFor(archive, u);
				LearningEngine engine = (LearningEngine) loaded[0];
				List<JSONObject> states = new ArrayList<>();
				for (LearningEngine.Topic t : ((LearningEngine.Content) loaded[1]).topics.values())
				{
					states.add(engine.topicState(t, (LearningEngine.Learner) loaded[2]));
				}
				List<String[]> topics = stale(states, fs.scope);
				boolean mail = emailAllowed(u.get("email"));
				if (!topics.isEmpty() && weekly.sendOnce("preshiftnudge", sent, key, u, zone, now, () -> push(u, now, topics, learnurl, mail)))
				{
					n++;
				}
			}
			catch (Exception e)
			{
				log.error("testu preshiftnudge: user " + u.getId(), e);
			}
		}
		return n;
	}

	/** The push (a learnernotification, kind preshift, no topic: the tap opens Hoy), then the email {subject, html, link, fromname, inline image}, null when inMail is false (sendOnce sends nothing); sendOnce has claimed the day's row already. */
	Object[] push(Data u, Instant inNow, List<String[]> inTopics, String inLearnurl, boolean inMail)
	{
		Date now = Date.from(inNow);
		Searcher ns = archive.getSearcher("learnernotification");
		Data n = ns.createNewData();
		n.setId(u.getId() + "_preshift_" + inNow.toEpochMilli());
		n.setValue("user", u.getId());
		n.setValue("actor", "tutor");
		n.setValue("actorname", module.tutorName(archive));
		n.setValue("type", "mission");
		n.setValue("kind", "preshift");
		n.setValue("datecreated", now);
		n.setValue("read", Boolean.FALSE);
		n.setValue("pushedat", now);
		n.setValue("text", PUSH_TEXT);
		ns.saveData(n, null);
		module.pushMission(archive, (TestUSocialModule) module.getModuleManager().getBean("TestUSocialModule"), n, now);
		if (!inMail)
		{
			return null;
		}
		Data persona = TestULearningModule.persona(archive);
		String tutor = persona == null || persona.getName() == null ? "TestU" : persona.getName();
		Object[] avatar = module.avatarRef(archive, persona, inLearnurl);
		// only the fragment carries the one-use sign-in token, like the Daily Challenge email
		String link = inLearnurl + "#/hoy?src=email&campaign=preshift&login=" + org.entermediadb.asset.modules.AdminModule.createLoginLink(archive.getSearcherManager(), u.getId());
		String[] m = content(TestULearningModule.givenName(u.get("firstName")), inTopics, tutor, (String) avatar[0], link);
		return new Object[] {m[0], m[1], link, tutor, avatar[1]};
	}
}
