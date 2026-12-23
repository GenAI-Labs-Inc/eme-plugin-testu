import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import tech.genailabs.tutor.EmailSkin;
import tech.genailabs.tutor.TestULearningModule;

/**
 * Pure checks of the email skins (no server): both skins carry the "Powered by TestU Learn" + GenAI Labs footer, Minsur has no dark
 * shell colour or Geist/Sora left, its logo sits above the card, and applying twice changes nothing.
 * Run: sh tools/wcheck.sh EmailSkinCheck. With dirs (sh tools/wcheck.sh is fixed-arg, so: java ... EmailSkinCheck <in> <out>):
 * every *.html under <in> (generic previews from the other checks) is written to <out>/{generic,minsur}/ for a visual diff.
 */
public class EmailSkinCheck
{
	static int failures = 0;
	static final String BASE = "https://minsur-b.genailabs.tech/site/learn/";
	static final Pattern DARK = Pattern.compile("#(0A0A0B|121215|222227|17171B|2C2C33|ECEBE7|D6D4D0|8B8F98|6B6F78|E8703A|F4F2EE|8F4A27|F8C6A4)\\b");

	public static void main(String[] args) throws Exception
	{
		String shell = TestULearningModule.loginCodeEmailContent(false, "Ana", "IRIS", null, "123456", "ana@x.pe")[1];
		check("generic", EmailSkin.apply(EmailSkin.GENERIC, BASE, shell));
		check("minsur", EmailSkin.apply(EmailSkin.MINSUR, BASE, shell));
		if (args.length == 2)
		{
			Path in = Path.of(args[0]), out = Path.of(args[1]);
			try (Stream<Path> files = Files.walk(in))
			{
				for (Path f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".html"))::iterator)
				{
					String html = Files.readString(f);
					for (String skin : new String[] {EmailSkin.GENERIC, EmailSkin.MINSUR})
					{
						String s = EmailSkin.apply(skin, BASE, html);
						check(skin + " " + in.relativize(f), s);
						Path o = out.resolve(skin).resolve(in.relativize(f));
						Files.createDirectories(o.getParent());
						Files.writeString(o, s);
					}
				}
			}
		}
		System.out.println(failures == 0 ? "EmailSkinCheck: all passed" : "EmailSkinCheck: " + failures + " FAILED");
		System.exit(failures == 0 ? 0 : 1);
	}

	static void check(String inName, String inHtml)
	{
		boolean minsur = inName.startsWith(EmailSkin.MINSUR);
		ok(inName + ": footer once", count(inHtml, "Powered by TestU Learn") == 1);
		ok(inName + ": GenAI Labs logo", inHtml.contains(BASE.replace("/site/learn/", "/site/mediadb/testu/email/genailabs_" + (minsur ? "black" : "white") + ".png")));
		ok(inName + ": idempotent", EmailSkin.apply(minsur ? EmailSkin.MINSUR : EmailSkin.GENERIC, BASE, inHtml).equals(inHtml));
		if (minsur)
		{
			Matcher m = DARK.matcher(inHtml);
			ok(inName + ": no dark colour left" + (m.find() ? " (" + m.group() + ")" : ""), !DARK.matcher(inHtml).find());
			ok(inName + ": no Geist/Sora", !inHtml.contains("Geist") && !inHtml.contains("Sora"));
			ok(inName + ": logo before card", inHtml.indexOf("minsur_logo_blue.png") > 0 && inHtml.indexOf("minsur_logo_blue.png") < inHtml.indexOf("tu-card\""));
			ok(inName + ": light scheme", inHtml.contains("color-scheme:light") && !inHtml.contains("dark"));
		}
		else
		{
			ok(inName + ": generic untouched but footer", !inHtml.contains("Nata Sans") && !inHtml.contains("minsur_logo"));
		}
	}

	static int count(String s, String sub)
	{
		int n = 0;
		for (int i = s.indexOf(sub); i >= 0; i = s.indexOf(sub, i + 1))
		{
			n++;
		}
		return n;
	}

	static void ok(String inName, boolean inOk)
	{
		if (!inOk)
		{
			failures++;
			System.out.println("FAIL " + inName);
		}
	}
}
