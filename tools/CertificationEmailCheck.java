import java.nio.file.Files;
import java.nio.file.Path;
import org.json.simple.JSONObject;
import tech.genailabs.tutor.CertificationEmail;
import tech.genailabs.tutor.CertificationEmail.Reminder;
import tech.genailabs.tutor.TestULearningModule;

/**
 * Pure checks of the certification reminder email: stages 30/14/7, once-per-stage key, copy, and that certification goals stay out
 * of the other emails. Run: sh tools/wcheck.sh CertificationEmailCheck. EMAIL_OUT=<dir> also writes the previews there.
 */
public class CertificationEmailCheck
{
	static int failures = 0;

	public static void main(String[] args) throws Exception
	{
		int[][] stages = {{31, 0}, {30, 30}, {15, 30}, {14, 14}, {8, 14}, {7, 7}, {0, 7}, {-1, 0}};
		for (int[] s : stages)
		{
			ok(s[0] + " days -> stage " + s[1], CertificationEmail.stage(s[0]) == s[1]);
		}
		Reminder r = reminder(30, "2027-01-22", "2027-01-08", false);
		String key = CertificationEmail.key("u1", r);
		ok("key", "u1_t1_20270122_cert30".equals(key));
		r.days = 20;
		ok("same stage, same key", key.equals(CertificationEmail.key("u1", r)));
		r.days = 14;
		ok("next stage, new key", !key.equals(CertificationEmail.key("u1", r)));
		r.days = 30;
		r.expiry = "2027-07-22";
		ok("renewed or extended, new key", !key.equals(CertificationEmail.key("u1", r)));

		String[] m = write("1-un-mes", reminder(30, "2027-01-22", "2027-01-08", false));
		ok("subject", "Ana, tu certificación de Ciberseguridad vence en 30 días".equals(m[0]));
		ok("window not open yet", m[1].contains("Podrás rendir la evaluación desde el 8 de enero."));
		ok("expiry date", m[1].contains("vigente hasta el 22 de enero"));
		m = write("2-dos-semanas", reminder(14, "2027-01-06", null, true));
		ok("window open", m[1].contains("La evaluación ya está abierta."));
		m = write("3-una-semana", reminder(7, "2026-12-30", null, false));
		ok("not startable yet", m[1].contains("Revisa en la app qué te falta"));
		ok("english", CertificationEmail.content(true, reminder(1, "2026-12-24", null, true), "Sully", null, "L")[0].endsWith("certification expires tomorrow"));

		JSONObject cert = new JSONObject(), target = new JSONObject();
		cert.put("deadlinesource", "certification");
		target.put("deadlinesource", "target");
		ok("certification goals left out of the other emails", TestULearningModule.certificationGoal("at_risk", cert) && TestULearningModule.certificationGoal("ready", null)
				&& !TestULearningModule.certificationGoal("at_risk", target) && !TestULearningModule.certificationGoal("pace", null));
		System.out.println(failures == 0 ? "CertificationEmailCheck: all passed" : "CertificationEmailCheck: " + failures + " FAILED");
		System.exit(failures == 0 ? 0 : 1);
	}

	static Reminder reminder(int inDays, String inExpiry, String inOpens, boolean inCanstart)
	{
		Reminder r = new Reminder();
		r.name = "Ana"; r.topicid = "t1"; r.topic = "Ciberseguridad"; r.days = inDays; r.expiry = inExpiry; r.windowopens = inOpens; r.canstart = inCanstart;
		return r;
	}

	static String[] write(String inName, Reminder r) throws Exception
	{
		String[] m = CertificationEmail.content(false, r, "IRIS", "cid:tutoravatar", "https://x/learn/#/certificaciones?src=email");
		String out = System.getenv("EMAIL_OUT");
		if (out != null)
		{
			Files.createDirectories(Path.of(out));
			Files.writeString(Path.of(out, inName + ".html"), m[1]);
		}
		return m;
	}

	static void ok(String inName, boolean inCond)
	{
		System.out.println((inCond ? "ok: " : "FAIL: ") + inName);
		failures += inCond ? 0 : 1;
	}
}
