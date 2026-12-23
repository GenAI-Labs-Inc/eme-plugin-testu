package tech.genailabs.tutor;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.entermediadb.asset.MediaArchive;

/**
 * The client skin of every TestU email, applied once at send time to emailShell's output (Daily Challenge, login code, weekly
 * summaries, supervisor digest, pre-shift nudge, certification reminders). Every skin gets the "Powered by TestU Learn" + GenAI Labs
 * footer; a client skin also recolours the generic dark shell and puts the client logo above the card. Mirrors the app's build-time
 * skin (app-genailabs TESTU_SKIN). Approved prototype: prototype-testu-learn/skins/emails (Diego 2026-12-23).
 */
public class EmailSkin
{
	public static final String GENERIC = "generic";
	public static final String MINSUR = "minsur";

	/** Logos served from the site (plugins/testu/html/testu/email, synced to webapp/site/mediadb/testu/email); public. */
	static final String IMG = "/site/mediadb/testu/email/";

	/** Generic dark shell colour -> Minsur colour (brand book: Azul corporativo 003DA5, Azul oscuro 2D314D, Gris claro E9E9E9). */
	static final Map<String, String> MINSUR_COLOURS = new LinkedHashMap<>();
	static
	{
		String[] m = {"0A0A0B", "F4F5F8", "121215", "FFFFFF", "222227", "E9E9E9", "17171B", "F4F5F8", "2C2C33", "DCDDE3", "ECEBE7", "2D314D",
				"D6D4D0", "2D314D", "8B8F98", "5E6278", "6B6F78", "64687F", "E8703A", "003DA5", "F4F2EE", "003DA5", "8F4A27", "A9C2FF",
				"F8C6A4", "C9D6FB"};
		for (int i = 0; i < m.length; i += 2)
		{
			MINSUR_COLOURS.put(m[i], m[i + 1]);
		}
	}
	static final Pattern COLOUR = Pattern.compile("#(" + String.join("|", MINSUR_COLOURS.keySet()) + ")\\b");
	static final String NATA = "font-family:'Nata Sans',-apple-system,'Segoe UI',Helvetica,Arial,sans-serif;";

	/**
	 * This server's skin: page property testuskin of the mediadb app (webapp/site/mediadb/_site.xconf, committed with the site, so
	 * it can't vanish like a catalog setting); generic when unset or unreadable.
	 */
	public static String of(MediaArchive inArchive)
	{
		try
		{
			String s = inArchive.getPageManager().getPage("/" + inArchive.getMediaDbId() + "/index.html").getProperty("testuskin");
			return s == null || s.trim().isEmpty() ? GENERIC : s.trim().toLowerCase();
		}
		catch (Exception e)
		{
			return GENERIC;
		}
	}

	/** inHtml (an emailShell page) in skin inSkin, logos made absolute against inBase (the learn URL; null = no logos). Pure. */
	public static String apply(String inSkin, String inBase, String inHtml)
	{
		if (inHtml == null || inHtml.contains("Powered by TestU Learn"))
		{
			return inHtml; // ponytail: already skinned (both send paths may see the same page)
		}
		boolean minsur = MINSUR.equals(inSkin);
		String footer = "<tr><td align=\"center\" style=\"padding:28px 8px 4px\"><div style=\"" + TestULearningModule.SANS
				+ "font-size:11px;font-weight:600;letter-spacing:0.12em;text-transform:uppercase;color:#8B8F98;padding-bottom:10px\">Powered by TestU Learn</div>"
				+ img(inBase, minsur ? "genailabs_black.png" : "genailabs_white.png", 120, "GenAI Labs", ";margin:0 auto") + "</td></tr>";
		String end = "</table></td></tr></table></body>";
		int at = inHtml.lastIndexOf(end);
		String html = at < 0 ? inHtml : inHtml.substring(0, at) + footer + inHtml.substring(at);
		if (!minsur)
		{
			return html;
		}
		String logo = img(inBase, "minsur_logo_blue.png", 132, "Minsur", "");
		if (!logo.isEmpty())
		{
			html = html.replace("<td class=\"tu-card\"", "<td style=\"padding:0 4px 18px\">" + logo + "</td></tr><tr><td class=\"tu-card\"");
		}
		html = html.replace("color:#0A0A0B;text-decoration", "color:#FFFFFF;text-decoration") // CTA label on the blue button
				.replace("content=\"dark\"", "content=\"light\"").replace("color-scheme:dark", "color-scheme:light")
				.replaceAll("family=Geist[^\"]*display=swap", "family=Nata+Sans:wght@400;600;700;800&display=swap")
				.replace(TestULearningModule.SANS, NATA).replace(TestULearningModule.MONO, NATA + "font-weight:700;")
				.replaceAll("font-family:Sora,([^\"]*?)font-weight:700", "font-family:'Nata Sans',$1font-weight:800") // headings Extra Bold
				.replace("font-family:Sora,", "font-family:'Nata Sans',");
		Matcher m = COLOUR.matcher(html);
		StringBuilder out = new StringBuilder();
		while (m.find())
		{
			m.appendReplacement(out, "#" + MINSUR_COLOURS.get(m.group(1)));
		}
		return m.appendTail(out).toString();
	}

	static String img(String inBase, String inFile, int inWidth, String inAlt, String inExtra)
	{
		String src = inBase == null ? null : TestULearningModule.absoluteUrl(inBase, IMG + inFile);
		return src == null ? "" : "<img src=\"" + src + "\" width=\"" + inWidth + "\" alt=\"" + inAlt + "\" style=\"display:block;width:" + inWidth
				+ "px;height:auto;border:0" + inExtra + "\">";
	}
}
