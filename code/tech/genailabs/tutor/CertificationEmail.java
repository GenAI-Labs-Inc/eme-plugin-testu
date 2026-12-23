package tech.genailabs.tutor;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.entermediadb.asset.MediaArchive;
import org.json.simple.JSONObject;
import org.openedit.Data;
import org.openedit.data.Searcher;

/**
 * The certification reminder email (catalog event certificationreminders, every 15 min): 1 month, 2 weeks and 1 week before a
 * learner's certification expires, at 10:00 in their own zone, one email per certification. Independent of the Daily Challenge and
 * weekly emails, which carry no learner certification content (Diego 2026-12-23). Passing the evaluation starts a new cycle with a
 * later expiry, so a renewed certification stops being reminded by itself.
 * Who: role permission PERMISSION, switch (catalog setting testu_certificationemail: on unless "false") and allowlist
 * (testu_certificationemail_only), via TestULearningModule.mayReceive. Once per certification, stage and expiry: a
 * dailychallengeemail row (key) is saved before the send, like every TestU email. A missed stage is caught up the next day; only the
 * nearest one goes out.
 */
public class CertificationEmail
{
	private static final Log log = LogFactory.getLog(CertificationEmail.class);

	public static final String PERMISSION = "testu_certificationemail";

	/** 10:00 local: not in the Daily Challenge's hour. */
	public static final int HOUR = 10;

	protected final TestULearningModule module;
	protected final MediaArchive archive;
	protected final LearningEngine engine;
	protected final ZoneId orgzone;

	public CertificationEmail(TestULearningModule inModule, MediaArchive inArchive)
	{
		module = inModule;
		archive = inArchive;
		engine = new LearningEngine(inArchive);
		orgzone = (ZoneId) engine.orgZone()[0];
	}

	/** One certification's reminder: what the mail says. */
	public static class Reminder
	{
		public String name, topicid, topic, expiry, windowopens; // days yyyy-MM-dd; windowopens null = the renewal window is open
		public int days; // calendar days to the expiry, org zone
		public boolean canstart;
	}

	/** Days-before stage for an expiry inDays away: 7, 14, 30, or 0 = no reminder (too early, or already expired). Pure. */
	public static int stage(long inDays)
	{
		return inDays < 0 || inDays > 30 ? 0 : inDays <= 7 ? 7 : inDays <= 14 ? 14 : 30;
	}

	/** Send key: once per certification, stage and expiry (a renewal or an extension moves the expiry: new reminders). Pure. */
	public static String key(String inUserid, Reminder r)
	{
		return inUserid + "_" + r.topicid + "_" + r.expiry.replace("-", "") + "_cert" + stage(r.days);
	}

	/** Sends every reminder due now; returns the number sent. */
	public int run()
	{
		module.grantPermissionOnce(archive, PERMISSION, "Certificaciones: recibir el email de vencimiento", "933", PERMISSION + "_granted");
		String on = archive.getCatalogSettingValue(PERMISSION), only = archive.getCatalogSettingValue(PERMISSION + "_only");
		if (!TestULearningModule.mayReceive(on, only, null, null, PERMISSION))
		{
			return 0;
		}
		if (TestULearningModule.learnUrl(archive) == null)
		{
			log.error("testu certificationemail: set catalog setting testu_learnurl (or siteroot); nothing sent");
			return 0;
		}
		Instant now = Instant.now();
		Searcher sent = archive.getSearcher("dailychallengeemail");
		WeeklySummaryEmail sender = new WeeklySummaryEmail(module, archive);
		Map<String, Collection> rolePerms = new HashMap<>();
		int n = 0;
		for (Object o : archive.query("certification").all().search())
		{
			String userid = ((Data) o).get("user"), topicid = ((Data) o).get("entitytopic");
			try
			{
				Data u = userid == null ? null : (Data) archive.getSearcher("user").searchById(userid);
				if (u == null || u.get("email") == null || u.get("email").trim().isEmpty() || !TestUAnalyticsModule.countsAsPerson(userid, u))
				{
					continue;
				}
				ZoneId zone = TestULearningModule.zoneOf(module.userZone(archive, userid), orgzone);
				if (now.atZone(zone).getHour() != HOUR
						|| !TestULearningModule.mayReceive(on, only, u.get("email"), module.rolePermissions(archive, userid, rolePerms), PERMISSION))
				{
					continue;
				}
				Reminder r = reminder(u, topicid);
				if (r != null && stage(r.days) > 0 && sender.sendOnce("certificationemail", sent, key(userid, r), u, zone, now, () -> mail(u, r)))
				{
					n++;
				}
			}
			catch (Exception e)
			{
				log.error("testu certificationemail: " + userid + " " + topicid, e); // one bad row must not stop the others
			}
		}
		return n;
	}

	/** u's certification on inTopicid as a Reminder, whatever its expiry; null = not certified, never expires, or no evaluation on offer. */
	Reminder reminder(Data u, String inTopicid)
	{
		// ponytail: content per learner (applyProfiles mutates it), as the weekly email does; fine at pilot scale.
		LearningEngine.Content content = engine.loadContent();
		LearningEngine.Learner l = engine.loadLearner(u.getId(), LearningEngine.jobrolesOf(u), LearningEngine.primaryJobroleOf(u));
		engine.applyProfiles(content, l);
		LearningEngine.Topic t = content.topics.get(inTopicid);
		if (t == null || !t.certification() || t.blueprint == null || !t.blueprint.usable())
		{
			return null;
		}
		Date now = new Date();
		JSONObject c = LearningEngine.certificationStatus(t, l, now, orgzone);
		if (c.get("expiry") == null)
		{
			return null;
		}
		Reminder r = new Reminder();
		r.name = TestULearningModule.givenName(u.get("firstName"));
		r.topicid = t.id;
		r.topic = t.title;
		r.expiry = (String) c.get("expiry");
		r.days = (int) ChronoUnit.DAYS.between(LocalDate.now(orgzone), LocalDate.parse(r.expiry));
		r.windowopens = "certified".equals(c.get("status")) ? (String) c.get("windowopens") : null;
		JSONObject e = LearningEngine.evaluationStatus(t, l, now, orgzone);
		r.canstart = Boolean.TRUE.equals(e.get("canstart")) || "in_progress".equals(e.get("status"));
		return r;
	}

	/**
	 * {subject, html, link, fromname, inline image or null}. The link has no sign-in token: minting one replaces the learner's
	 * previous token and would break the button of that morning's Daily Challenge email.
	 */
	Object[] mail(Data u, Reminder r)
	{
		String learnurl = TestULearningModule.learnUrl(archive);
		Data persona = TestULearningModule.persona(archive);
		String tutor = persona == null || persona.getName() == null ? "TestU" : persona.getName();
		String link = learnurl + "#/certificaciones?src=email&campaign=certification";
		Object[] avatar = module.avatarRef(archive, persona, learnurl);
		String[] m = content(WeeklySummaryEmail.english(u, persona), r, tutor, (String) avatar[0], link);
		return new Object[] {m[0], m[1], link, tutor, avatar[1]};
	}

	/** {subject, html}. Pure. */
	public static String[] content(boolean en, Reminder r, String inTutor, String inAvatar, String inLink)
	{
		boolean named = r.name != null && !r.name.isEmpty();
		String when = r.days == 0 ? (en ? "today" : "hoy") : r.days == 1 ? (en ? "tomorrow" : "mañana") : (en ? "in " : "en ") + r.days + (en ? " days" : " días");
		String subject = en ? (named ? r.name + ", your " : "Your ") + r.topic + " certification expires " + when
				: (named ? r.name + ", tu" : "Tu") + " certificación de " + r.topic + " vence " + when;
		String heading = en ? "Your certification expires " + when : "Tu certificación vence " + when;
		String expiry = WeeklySummaryEmail.date(en, r.expiry);
		String todo = r.windowopens != null ? (en ? "You can take the evaluation from " + WeeklySummaryEmail.date(en, r.windowopens) + ". Use these days to review the topic."
						: "Podrás rendir la evaluación desde el " + WeeklySummaryEmail.date(en, r.windowopens) + ". Aprovecha estos días para repasar el tema.")
				: r.canstart ? (en ? "The evaluation is open. Take it and pass it before that day to renew." : "La evaluación ya está abierta. Ríndela y apruébala antes de ese día para renovarla.")
						: (en ? "To renew it you need to pass the evaluation. Check in the app what you need before taking it."
								: "Para renovarla debes aprobar la evaluación. Revisa en la app qué te falta para rendirla.");
		String inner = WeeklySummaryEmail.p(en ? (named ? "Hi " + r.name + "," : "Hi,") : (named ? "Hola " + r.name + ":" : "Hola:"))
				+ WeeklySummaryEmail.callout(en ? r.topic + " · valid until " + expiry : r.topic + " · vigente hasta el " + expiry)
				+ WeeklySummaryEmail.p(todo)
				+ WeeklySummaryEmail.button(inLink, en ? "View my certification" : "Ver mi certificación");
		String foot = en ? "You get this reminder because you hold a certification in TestU. If the button doesn’t work, open the app and sign in with your email."
				: "Recibes este recordatorio porque tienes una certificación en TestU. Si el botón no funciona, abre la app e ingresa con tu correo.";
		String html = TestULearningModule.emailShell(en, subject, en ? "Valid until " + expiry + "." : "Vigente hasta el " + expiry + ".", inTutor, inAvatar,
				en ? "CERTIFICATION" : "CERTIFICACIÓN", heading, inner, en ? "You’ve got this!" : "¡Tú puedes!", foot);
		return new String[] {subject, html};
	}
}
