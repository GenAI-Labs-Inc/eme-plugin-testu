import sys; sys.path.insert(0, '.')
from gen_common import *
OUT = sys.argv[1]
TOPICS = '''[
    { id: "mp", title: "Manejo de materiales peligrosos", meta: "IRIS recomienda 5 min antes de tu turno", level: "competent", freshness: "necesita_repaso", hue: "#5a4636" },
    { id: "cs", title: "Ciberseguridad", meta: "IRIS recomienda 5 min antes de tu turno", level: "competent", freshness: "conviene_repasar", hue: "#2f4652" },
    { id: "loto", title: "Bloqueo y etiquetado (LOTO)", meta: "Obligatorio para tu rol", level: "expert", freshness: "al_dia", hue: "#3d4a3a" },
    { id: "pa", title: "Primeros auxilios", meta: "Modo Aprender disponible", level: "beginner", freshness: "al_dia", hue: "#523a3f" }
  ]'''
ROWJS = r'''
  const open = (this.state && this.state.open) || null;
  const rows = (xs) => xs.map(x => { const p = pill(x); return { title: x.title, meta: x.meta, pill: p.text, cls: p.cls, tip: p.tip,
    thumb: "background:linear-gradient(135deg," + x.hue + ",#17171B);", open: open === x.id, toggle: () => this.setState({ open: open === x.id ? null : x.id }) }; });
'''
TOPICROW = '''
    <sc-for list="{{ topics }}" as="t" hint-placeholder-count="4">
      <div style="display:flex;gap:14px;align-items:flex-start;padding:8px 0;">
        <div class="thumb" style="{{ t.thumb }}"></div>
        <div style="flex:1;min-width:0;">
          <div style="font-weight:600;font-size:15px;line-height:1.3;">{{ t.title }}</div>
          <div class="meta" style="margin:3px 0 7px;font-size:11px;">{{ t.meta }}</div>
          <button class="{{ t.cls }}" onClick="{{ t.toggle }}" aria-expanded="{{ t.open }}">{{ t.pill }}</button>
          <sc-if value="{{ t.open }}" hint-placeholder-val="{{ false }}"><div class="tip" role="note" style="margin-top:8px;">{{ t.tip }}</div></sc-if>
        </div>
        <span aria-hidden="true" style="color:var(--faint);font-size:18px;line-height:56px;">›</span>
      </div>
    </sc-for>'''

main = page("Temas", (390,844), f'''
<div class="ph">
  {SBAR}
  <div class="scr">
    <div><h1 class="h1" style="font-size:24px;">Tus temas</h1>
    <p class="sub" style="margin-top:6px;">Operaciones · 4 obligatorios para tu rol</p></div>
    <div class="iris"><div class="av"></div><div><div class="eyebrow">IRIS · TU TUTOR</div>
      <div style="font-size:12.5px;line-height:1.5;margin-top:3px;">Tu turno empieza mañana. Repasa los 2 temas marcados y llegas al día.</div></div></div>
    {TOPICROW}
    <p class="note">Toca la etiqueta de un tema para saber qué significa.</p>
  </div>
  {TABS("TEMAS")}
</div>''', "renderVals() {" + PILLJS + ROWJS + f"  return {{ topics: rows({TOPICS}) }};\n}}")

regreso = page("Regreso", (390,844), f'''
<div class="ph">
  {SBAR}
  <div class="scr">
    <div class="meta" style="font-size:11.5px;">Martes, 1 de diciembre · Minsur · San Rafael</div>
    <h1 class="h1" style="font-size:26px;">Bienvenido de vuelta, Carlos.<br>Ponte al día en <span style="color:var(--orange)">5 minutos</span>.</h1>
    <div class="iris"><div class="av"></div><div><div class="eyebrow">IRIS · TU TUTOR</div>
      <div class="chat" style="margin-top:3px;font-size:12.5px;">Después de 14 días es normal olvidar algo. Tu nivel no cambia: Competente en Ciberseguridad sigue siendo tuyo.</div></div></div>
    <div class="card" style="border-left:3px solid var(--orange);display:flex;flex-direction:column;gap:6px;">
      <div class="eyebrow" style="color:var(--orange);">PUESTA AL DÍA</div>
      <div style="font-weight:600;font-size:15px;">Lo que más conviene repasar</div>
      {TOPICROW}
      <a class="cta" href="AlDia.dc.html" style="margin-top:6px;">Ponerme al día</a>
    </div>
  </div>
  {TABS("HOY")}
</div>''', "renderVals() {" + PILLJS + ROWJS + '''  return { topics: rows([
    { id: "mp", title: "Manejo de materiales peligrosos", meta: "3 preguntas", level: "competent", freshness: "necesita_repaso", hue: "#5a4636" },
    { id: "cs", title: "Ciberseguridad", meta: "2 preguntas", level: "competent", freshness: "conviene_repasar", hue: "#2f4652" }
  ]) };
}''')

aldia = page("Al día otra vez", (390,844), f'''
<div class="ph">
  {SBAR}
  <div class="scr" style="padding-top:60px;">
    <svg aria-hidden="true" width="44" height="44" viewBox="0 0 24 24" fill="none" stroke="var(--green-t)" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"></circle><path d="M7.5 12.5l3 3 6-6.5"></path></svg>
    <h1 class="h1" style="font-size:26px;">¡Al día otra vez!</h1>
    <p class="chat" style="margin:0;">Buen repaso. Vuelves a tu turno con estos temas frescos.</p>
    <div class="card" style="display:flex;flex-direction:column;gap:2px;">
      <div class="eyebrow" style="margin-bottom:6px;">TUS TEMAS OBLIGATORIOS</div>
      <sc-for list="{{{{ topics }}}}" as="t" hint-placeholder-count="4">
        <div style="display:flex;justify-content:space-between;align-items:center;gap:10px;padding:9px 0;border-top:1px solid var(--line);">
          <span class="rowt" style="font-size:13px;">{{{{ t.title }}}}</span><span class="{{{{ t.cls }}}}">{{{{ t.pill }}}}</span>
        </div>
      </sc-for>
    </div>
    <div style="flex:1"></div>
    <a class="cta" href="Main.dc.html">Volver a Hoy</a>
  </div>
  {TABS("HOY")}
</div>''', "renderVals() {" + PILLJS + '''  return { topics: [
    { title: "Manejo de materiales peligrosos", level: "competent", freshness: "al_dia" },
    { title: "Ciberseguridad", level: "competent", freshness: "al_dia" },
    { title: "Bloqueo y etiquetado (LOTO)", level: "expert", freshness: "al_dia" },
    { title: "Primeros auxilios", level: "beginner", freshness: "al_dia" }
  ].map(x => { const p = pill(x); return { title: x.title, pill: p.text, cls: p.cls }; }) };
}''')

items = [("Cómo reconocer un correo de phishing","Remitentes falsos, enlaces que no coinciden y urgencia inventada."),
         ("USB y equipos que no son de la empresa","Por qué no conectarlos a los equipos de la operación."),
         ("Contraseñas y verificación en dos pasos","Qué hacer si alguien te pide tu clave o un código.")]
lis = "".join(f'''<li style="display:flex;gap:12px;padding:12px 0;border-top:1px solid var(--line);">
        <span style="font-family:var(--mono);font-size:12px;color:var(--orange);width:16px;flex:none;padding-top:1px;">{i+1}</span>
        <div><div class="rowt" style="font-size:13.5px;">{a}</div><div class="meta" style="font-size:11.5px;margin-top:2px;line-height:1.45;">{b}</div></div></li>''' for i,(a,b) in enumerate(items))
siguiente = page("Siguiente paso", (390,844), f'''
<div class="ph">
  {SBAR}
  <div class="scr">
    <div class="eyebrow" style="color:var(--orange);">CIBERSEGURIDAD · TU SIGUIENTE PASO</div>
    <h1 class="h1" style="font-size:24px;">Repasemos estos 3 conceptos</h1>
    <div class="iris"><div class="av"></div><div class="chat" style="font-size:12.5px;">Tus últimas respuestas me muestran dónde enfocar el repaso. Te los explico con ejemplos de tu trabajo y con eso vuelves a estar al día en <i style="color:var(--ink-dim)">Competente</i>.</div></div>
    <ol class="card" style="list-style:none;margin:0;padding:4px 16px;">{lis}</ol>
    <p class="note">Conceptos de ejemplo; en la app salen de tus respuestas.</p>
    <div style="flex:1"></div>
    <a class="cta" href="AlDia.dc.html">Empezar con IRIS</a>
  </div>
  {TABS("HOY")}
</div>''')

aviso = page("Aviso antes del turno", (390,844), f'''
<div class="ph" style="background:#000;">
  <div style="padding:46px 14px 14px;background:linear-gradient(#1c2328,#0A0A0B);">
    <div style="text-align:center;font-family:var(--display);font-size:54px;font-weight:600;line-height:1;color:#fff;">18:00</div>
    <div style="text-align:center;font-size:13px;color:#C9D3D8;margin:6px 0 18px;">Domingo 29 de noviembre</div>
    <div style="background:rgba(40,40,44,.85);border-radius:18px;padding:11px 13px;display:flex;gap:10px;">
      <div style="width:34px;height:34px;border-radius:8px;background:var(--bg);border:1px solid var(--line2);flex:none;display:flex;align-items:center;justify-content:center;font:700 11px var(--display);color:var(--orange);">TU</div>
      <div style="flex:1;font-size:13px;line-height:1.35;color:#fff;"><div style="display:flex;justify-content:space-between;"><b>IRIS · TestU</b><span style="color:#aaa;font-size:12px;">ahora</span></div>
      Mañana vuelves al turno: 5 minutos para ponerte al día.</div>
    </div>
    <div class="note" style="text-align:center;margin-top:8px;color:var(--mut);">Pantalla de bloqueo: el aviso no nombra temas.</div>
  </div>
  <div class="scr" style="background:var(--bg);padding-top:14px;">
    <div class="eyebrow">PERFIL · VISIBILIDAD</div>
    <div class="card" style="display:flex;gap:12px;align-items:flex-start;">
      <svg aria-hidden="true" width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="var(--mut)" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" style="flex:none;margin-top:2px;"><path d="M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z"></path><circle cx="12" cy="12" r="3"></circle></svg>
      <div><div class="rowt" style="font-size:13.5px;">Tu supervisor ve tu preparación en los temas obligatorios</div>
      <div class="meta" style="font-size:11.5px;margin-top:3px;line-height:1.5;">Solo tu nivel y si estás al día. Tus conversaciones con IRIS no se comparten.</div></div>
    </div>
    <p class="note">Se muestra una vez al activarse las alertas y queda siempre en Perfil.</p>
  </div>
</div>''')

for n, h in [("Main", main), ("Regreso", regreso), ("AlDia", aldia), ("Siguiente", siguiente), ("Aviso", aviso)]:
    open(f"{OUT}/{n}.dc.html", "w").write(h)
print("ok")
