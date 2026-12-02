FONTS = '<link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=Sora:wght@600;700&amp;family=Geist:wght@400;500;600;700&amp;family=Geist+Mono:wght@500&amp;display=swap">'
CSS = r"""
:root{--bg:#0A0A0B;--card:#121215;--card2:#17171B;--raised:#1A1A1E;--well:#0D0D0F;--line:#222227;--line2:#2C2C33;--track:#26262C;--idle:#3A3A40;
--ink:#ECEBE7;--ink-soft:#D6D4D0;--ink-dim:#C2C1BD;--mut:#8B8F98;--faint:#6B6F78;--sel:#B9B7B2;
--orange:#E8703A;--blue:#7FB2E5;--green:#4CA97A;--green-t:#7DBB9C;--amber:#D9A23F;--red:#C25555;--red-t:#D08B8B;--gold:#CDB96A;
--green-b:#2F6A4C;--gold-b:#8A7A3A;--amber-b:#7A5C1E;--red-b:#6E3535;--cta:#F4F2EE;
--display:'Sora',ui-sans-serif,system-ui,sans-serif;--body:'Geist',ui-sans-serif,system-ui,-apple-system,sans-serif;--mono:'Geist Mono',ui-monospace,Menlo,monospace}
body{margin:0;background:var(--bg)}
*{box-sizing:border-box}
.ph{width:390px;height:844px;background:var(--bg);color:var(--ink);font-family:var(--body);font-size:13.5px;line-height:1.6;display:flex;flex-direction:column;overflow:hidden}
.scr{flex:1;overflow-y:auto;padding:18px 18px 20px;display:flex;flex-direction:column;gap:14px;scrollbar-width:none}
.h1{font-family:var(--display);font-weight:700;font-size:22px;letter-spacing:-0.01em;line-height:1.25;margin:0;color:var(--ink)}
.sub{font-size:11.5px;color:var(--mut);line-height:1.5;margin:0}
.eyebrow{font-family:var(--mono);font-weight:500;font-size:9.5px;letter-spacing:.14em;text-transform:uppercase;color:var(--mut)}
.card{background:var(--card);border:1px solid var(--line);border-radius:16px;padding:16px}
.rowt{font-weight:600;font-size:12.5px;color:var(--ink)}
.meta{font-size:10.5px;color:var(--mut)}
.note{font-size:10px;line-height:1.55;color:var(--faint)}
.chat{font-size:13.5px;line-height:1.62;color:var(--ink-soft)}
.pill{display:inline-flex;align-items:center;gap:5px;padding:3px 10px;border-radius:999px;border:1px solid var(--line2);font:600 10.5px var(--body);color:var(--mut);background:transparent;white-space:nowrap;cursor:pointer}
.p-green{color:var(--green-t);border-color:var(--green-b)} .p-gold{color:var(--gold);border-color:var(--gold-b)}
.p-amber{color:var(--amber);border-color:var(--amber-b)} .p-red{color:var(--red-t);border-color:var(--red-b)} .p-gray{color:var(--mut);border-color:var(--line2)}
.tip{background:var(--card2);border:1px solid var(--line);border-radius:6px;padding:7px 10px 8px;font-size:11px;line-height:1.45;color:var(--ink)}
.cta{display:block;width:100%;text-align:center;background:var(--cta);color:#0A0A0B;font:600 14px var(--body);padding:13px 16px;border-radius:10px;border:0;text-decoration:none;cursor:pointer}
.ghost{display:inline-block;text-align:center;background:transparent;color:var(--ink);font:600 13px var(--body);padding:11px 16px;border-radius:10px;border:1px solid var(--line2);text-decoration:none;cursor:pointer}
.iris{display:flex;gap:10px;align-items:flex-start}
.av{width:38px;height:38px;border-radius:50%;flex:none;background:radial-gradient(circle at 50% 38%,#C9A27A 0 30%,#3B5A66 31% 100%);border:1px solid var(--line2)}
.thumb{width:56px;height:56px;border-radius:10px;flex:none;border:1px solid var(--line2)}
.tabbar{flex:none;height:56px;border-top:1px solid var(--line);display:flex;justify-content:space-around;align-items:stretch;font-family:var(--mono);font-size:9.5px;letter-spacing:.14em;color:var(--faint)}
.tabbar span{display:flex;align-items:center;border-top:2px solid transparent;margin-top:-1px}
.tabbar .on{color:var(--ink);border-top-color:var(--orange)}
.sbar{height:34px;flex:none;display:flex;justify-content:space-between;align-items:center;padding:0 22px;font-family:var(--mono);font-size:11px;color:var(--mut)}
/* console */
.con{display:flex;min-height:100%;width:100%;background:var(--bg);color:var(--ink);font-family:var(--body);font-size:13px;line-height:1.5}
.side{width:220px;flex:none;border-right:1px solid var(--line);padding:30px 0 0}
.logo{font-family:var(--display);font-weight:700;font-size:21px;letter-spacing:.02em;padding:0 22px 40px;color:var(--ink)}
.nav a,.nav span{display:block;font-family:var(--mono);font-weight:500;font-size:11.5px;letter-spacing:.14em;text-transform:uppercase;color:var(--mut);padding:11px 34px;text-decoration:none;position:relative}
.nav .on{color:var(--ink)} .nav .on::before{content:"";position:absolute;left:20px;top:10px;bottom:10px;width:2px;background:var(--orange)}
.main{flex:1;padding:30px 24px 48px;min-width:0}
.ctitle{font-family:var(--display);font-weight:700;font-size:20px;letter-spacing:-0.01em;margin:0}
.reading{font-family:var(--display);font-weight:600;font-size:14px;line-height:1.45;color:var(--ink);margin:0}
.muted{font-size:12px;color:var(--mut)}
.foot{font-size:10px;line-height:1.55;color:var(--mut)}
.hr{border:0;border-top:1px solid var(--line);margin:16px 0}
.seg{display:inline-flex;border:1px solid var(--line2);border-radius:8px;overflow:hidden}
.seg button{background:transparent;border:0;border-right:1px solid var(--line2);color:var(--mut);font:500 12px var(--body);padding:7px 12px;cursor:pointer}
.seg button:last-child{border-right:0} .seg button[aria-pressed="true"]{background:var(--card2);color:var(--ink)}
.kpis{display:grid;grid-template-columns:repeat(3,1fr);border-top:1px solid var(--line);border-bottom:1px solid var(--line)}
.kpi{padding:20px 16px;border-right:1px solid var(--line)} .kpi:last-child{border-right:0}
.big{font-family:var(--mono);font-weight:500;font-size:22px;margin:14px 0 6px}
table.t{width:100%;border-collapse:collapse;font-size:12.5px}
table.t th{text-align:left;font-weight:500;font-size:11px;color:var(--mut);padding:10px 12px;border-bottom:1px solid var(--line)}
table.t td{padding:12px 12px;border-bottom:1px solid var(--line);vertical-align:top}
.opt{display:block;width:100%;text-align:left;padding:12px 14px;border-radius:10px;cursor:pointer;font-family:inherit;color:var(--ink);border:1px solid var(--line2);background:transparent}
.opt[aria-pressed="true"]{border-color:var(--sel);background:var(--raised)}
.opt .d{display:block;font-size:12px;line-height:1.45;color:var(--mut);margin-top:3px}
.tag{font:500 9px var(--mono);letter-spacing:.12em;text-transform:uppercase;color:var(--mut);border:1px solid var(--line2);border-radius:4px;padding:1px 5px;margin-left:8px;vertical-align:2px}
.setrow{display:grid;grid-template-columns:300px 1fr;gap:28px;padding:20px 0;border-bottom:1px solid var(--line)}
.setrow:last-child{border-bottom:0}
.setrow h3{font-family:var(--body);font-weight:600;font-size:13.5px;margin:0}
.setrow p{font-size:12px;line-height:1.5;color:var(--mut);margin:5px 0 0}
.code{font:500 10px var(--mono);color:var(--faint)}
.step{width:32px;height:32px;border-radius:8px;border:1px solid var(--line2);background:transparent;color:var(--ink);font-size:16px;cursor:pointer}
.val{font-family:var(--mono);font-weight:500;font-size:14px;min-width:76px;text-align:center}
.switch{position:relative;width:40px;height:22px;border-radius:999px;border:0;cursor:pointer;padding:0}
.warn{font-size:12px;color:var(--amber);border:1px solid var(--amber-b);border-radius:8px;padding:8px 10px;margin-top:10px;background:#291F10}
"""
def page(title, preview, markup, script="renderVals() { return { }; }"):
    return f'''<!doctype html>
<html lang="es">
<head>
<meta charset="utf-8">
<title>{title}</title>
<script src="./support.js"></script>
</head>
<body>
<x-dc>
<helmet>
{FONTS}
<style>{CSS}</style>
</helmet>
{markup}
</x-dc>
<script type="text/x-dc" data-dc-script data-props='{{"$preview":{{"width":{preview[0]},"height":{preview[1]}}}}}'>
class Component extends DCLogic {{
{script}
}}
</script>
</body>
</html>
'''
TABS = lambda on: '<div class="tabbar" aria-hidden="true">' + ''.join(f'<span class="{"on" if t==on else ""}">{t}</span>' for t in ["HOY","TEMAS","IRIS","DASHBOARD"]) + '</div>'
SBAR = '<div class="sbar" aria-hidden="true"><span>9:41</span><span>●●● 5G</span></div>'
# freshness pill: colour = level when al_dia, amber / red when it needs review (ponytail: one rule, mirrors _masteryStyle)
PILLJS = r'''
  const LVL = { beginner: ["Principiante", "p-amber", "Principiante: estás empezando; cada respuesta te acerca."], competent: ["Competente", "p-gold", "Competente: ya lo sabes aplicar; es la meta de tu puesto."], expert: ["Experto", "p-green", "Experto: lo dominas."] };
  const FR = { al_dia: ["Al día", null, "Al día: lo practicaste hace poco y lo tienes fresco."], conviene_repasar: ["Conviene repasar", "p-amber", "Conviene repasar: hace tiempo que no lo practicas y es probable que hayas olvidado algo."], necesita_repaso: ["Necesita repaso", "p-red", "Necesita repaso: pasó bastante tiempo y es probable que hayas olvidado parte de lo que tu puesto requiere."] };
  const pill = (x) => { const l = LVL[x.level], f = FR[x.freshness]; return { text: l[0] + " · " + f[0], cls: "pill " + (f[1] || l[1]), tip: l[2] + " " + f[2] + " Tu nivel ganado no baja." }; };
'''
