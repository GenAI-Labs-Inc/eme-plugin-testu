import sys; sys.path.insert(0, '.')
from gen_common import *
OUT = sys.argv[1]
def side(on):
    items = [("Resumen",None),("Actividad",None),("Dominio",None),("Previsión",None),("Personas",None),("Conversaciones",None),("Términos",None),("Progresión",None),("Certificaciones",None),("Preparación","Preparacion.dc.html"),("Requiere atención","Atencion.dc.html")]
    nav = "".join((f'<span class="on">{n}</span>' if n==on else (f'<a href="{h}">{n}</a>' if h else f'<span>{n}</span>')) for n,h in items)
    return f'<div class="side"><div class="logo">minsur</div><nav class="nav">{nav}</nav></div>'
TOP = lambda t: f'<div style="display:flex;justify-content:space-between;align-items:center;"><h1 class="ctitle">{t}</h1><span style="width:30px;height:30px;border-radius:50%;background:#6E87A6;border:1px solid var(--line2);display:flex;align-items:center;justify-content:center;font:600 11px var(--body);">DJ</span></div>'

def opts(name):
    return f'''<div style="display:flex;flex-direction:column;gap:8px;">
          <sc-for list="{{{{ {name} }}}}" as="o" hint-placeholder-count="3">
            <button class="opt" onClick="{{{{ o.pick }}}}" aria-pressed="{{{{ o.on }}}}"><span class="rowt" style="font-size:13px;">{{{{ o.title }}}}</span><sc-if value="{{{{ o.isDefault }}}}" hint-placeholder-val="{{{{ false }}}}"><span class="tag">por defecto</span></sc-if><span class="d">{{{{ o.desc }}}}</span></button>
          </sc-for></div>'''
def row(h, p, code, right):
    return f'''<div class="setrow"><div><h3>{h}</h3><p>{p}</p><div class="code" style="margin-top:8px;">{code}</div></div><div>{right}</div></div>'''
def stepper(down, text, up, hint, lab):
    return f'''<div style="display:flex;align-items:center;gap:10px;"><button class="step" onClick="{{{{ {down} }}}}" aria-label="{lab} menos">−</button><span class="val">{{{{ {text} }}}}</span><button class="step" onClick="{{{{ {up} }}}}" aria-label="{lab} más">+</button><span class="muted" style="margin-left:6px;">{hint}</span></div>'''

prep = page("Preparación", (1280,1700), f'''
<div class="con">{side("Preparación")}
  <div class="main">
    {TOP("Preparación")}
    <div class="iris" style="margin-top:22px;"><div class="av" style="width:28px;height:28px;"></div><div><div class="eyebrow">IRIS</div>
      <p class="reading" style="margin-top:6px;">Aquí decides cómo TestU cuida que cada persona mantenga lo que ya aprendió.<br>TestU solo señala: nunca bloquea un turno ni baja el nivel ganado.</p></div></div>
    <hr class="hr" style="margin-top:22px;">
    <div class="card" style="padding:4px 22px;border-radius:12px;">
      {row("Alertas de preparación","Cuándo una persona aparece como «Acción» ante su supervisor. Quien necesita repaso siempre aparece como «Repaso».","testu_readiness_alerts",opts("alertOpts"))}
      {row("Días de gracia tras el regreso","Cuántos días tiene una persona, desde que vuelve, para hacer su repaso antes de aparecer como «Acción».","testu_readiness_graceday",stepper("graceDown","graceText","graceUp","Entre 0 y 14 · por defecto 2","Un día") + '<sc-if value="{{ graceUnused }}" hint-placeholder-val="{{ false }}"><div class="warn">Con las alertas elegidas este valor no se usa: solo cuenta con «Confirmadas + no hizo el repaso» o «Todo».</div></sc-if>')}
      {row("Temas que cuentan","Qué temas revisa la preparación. Los temas críticos se marcan en cada tema.","testu_readiness_scope",opts("scopeOpts"))}
      {row("Aviso al supervisor","Cómo se entera el supervisor. Supervisor = responsable de la Unidad de la persona. Las alertas nunca incluyen conversaciones con IRIS.","testu_readiness_notify",opts("notifyOpts") + '<sc-if value="{{ emailOn }}" hint-placeholder-val="{{ true }}"><div class="muted" style="margin-top:10px;line-height:1.5;">Un correo al día por supervisor, solo si hay filas nuevas en «Acción». <span style="color:var(--amber);">2 Unidades sin responsable</span>: sus alertas quedan solo en la consola.</div></sc-if>')}
      {row("Aviso antes del turno","IRIS escribe a la persona en su último día de descanso, a la hora elegida, solo si tiene temas por repasar.","testu_preshift_nudge · testu_preshift_hour",
        '<div style="display:flex;align-items:center;gap:12px;"><button class="switch" onClick="{{ togglePreshift }}" role="switch" aria-checked="{{ preshift }}" aria-label="Aviso antes del turno" style="{{ switchStyle }}"><span style="{{ knobStyle }}"></span></button><span class="rowt" style="font-size:13px;">{{ preshiftText }}</span></div>'
        + '<sc-if value="{{ preshift }}" hint-placeholder-val="{{ true }}"><div style="margin-top:14px;">' + stepper("hourDown","hourText","hourUp","Hora de la empresa · por defecto 18:00","Una hora") + '</div></sc-if>'
        + '<div class="tip" style="margin-top:12px;display:inline-block;">Notificación: «Mañana vuelves al turno: 5 minutos para ponerte al día.» · El correo sí nombra los temas.</div>')}
      {row("Meta de recuerdo","Qué tan seguido vuelve una pregunta al repaso diario. Más exigente = repasos más frecuentes y más cortos.","testu_retention_target",opts("targetOpts"))}
      {row("Margen del estado","Cuánto puede bajar un tema antes de cambiar de estado (por ejemplo de «Al día» a «Conviene repasar»), para que no cambie de un día a otro.","testu_freshness_margin",stepper("marginDown","marginText","marginUp","Entre 0 y 20 · por defecto 5","Un punto"))}
    </div>
    <sc-if value="{{{{ transparency }}}}" hint-placeholder-val="{{{{ true }}}}">
      <p class="foot" style="margin-top:14px;font-size:11.5px;">Con las alertas activas, cada persona ve una vez, y siempre en su Perfil: «Tu supervisor ve tu preparación en los temas obligatorios.»</p>
    </sc-if>
    <div style="margin-top:20px;display:flex;align-items:center;gap:12px;">
      <button class="cta" style="width:auto;padding:11px 18px;font-size:13px;" onClick="{{{{ save }}}}">Guardar cambios</button>
      <button class="ghost" onClick="{{{{ reset }}}}">Volver a los valores por defecto</button>
      <sc-if value="{{{{ saved }}}}" hint-placeholder-val="{{{{ false }}}}"><span role="status" class="muted" style="color:var(--green-t);">Guardado. Se aplica en el próximo cálculo.</span></sc-if>
    </div>
  </div>
</div>''', r'''renderVals() {
  const DEF = { alerts: "noshow", grace: 2, scope: "required", notify: "email", preshift: true, hour: 18, target: "normal", margin: 5 };
  const s = Object.assign({}, DEF, this.state || {});
  const set = (patch) => this.setState(Object.assign({}, patch, { saved: false }));
  const clamp = (v, lo, hi) => Math.min(hi, Math.max(lo, v));
  const mk = (key, list) => list.map(a => ({ title: a.title, desc: a.desc, on: s[key] === a.id, isDefault: a.id === DEF[key], pick: () => set({ [key]: a.id }) }));
  return {
    alertOpts: mk("alerts", [
      { id: "off", title: "Apagadas", desc: "Nadie aparece como «Acción». La consola solo muestra quién necesita repaso." },
      { id: "confirmed", title: "Solo confirmadas", desc: "«Acción» cuando sus respuestas desde el regreso confirman que olvidó, o ante una respuesta segura pero incorrecta en un tema crítico." },
      { id: "noshow", title: "Confirmadas + no hizo el repaso", desc: "Además, «Acción» si no hizo su repaso dentro de los días de gracia tras volver." },
      { id: "all", title: "Todo, incluida la predicción", desc: "Además, «Acción» solo por predicción: necesita repaso y su turno empieza mañana." }]),
    scopeOpts: mk("scope", [
      { id: "required", title: "Temas obligatorios", desc: "Todos los temas con un nivel requerido para el rol de la persona." },
      { id: "critical", title: "Solo temas críticos", desc: "Solo los obligatorios marcados como críticos." }]),
    notifyOpts: mk("notify", [
      { id: "console", title: "Solo en la consola", desc: "El supervisor ve la lista «Requiere atención»." },
      { id: "email", title: "Consola + correo al supervisor", desc: "Además, un correo con las personas que requieren acción." }]),
    targetOpts: mk("target", [
      { id: "flex", title: "Flexible", desc: "Repasa cuando la probabilidad de recordar baja de 80 %. Menos repasos." },
      { id: "normal", title: "Normal", desc: "Repasa cuando baja de 85 %." },
      { id: "strict", title: "Exigente", desc: "Repasa cuando baja de 90 %. Más repasos, más cortos." }]),
    emailOn: s.notify === "email",
    graceText: s.grace === 1 ? "1 día" : s.grace + " días",
    graceDown: () => set({ grace: clamp(s.grace - 1, 0, 14) }), graceUp: () => set({ grace: clamp(s.grace + 1, 0, 14) }),
    graceUnused: s.alerts === "off" || s.alerts === "confirmed",
    preshift: s.preshift, preshiftText: s.preshift ? "Activado" : "Desactivado", togglePreshift: () => set({ preshift: !s.preshift }),
    switchStyle: "background:" + (s.preshift ? "#2F6A4C" : "#2C2C33") + ";",
    knobStyle: "position:absolute;top:3px;left:" + (s.preshift ? "21px" : "3px") + ";width:16px;height:16px;border-radius:50%;background:" + (s.preshift ? "#ECEBE7" : "#8B8F98") + ";",
    hourText: String(s.hour).padStart(2, "0") + ":00",
    hourDown: () => set({ hour: (s.hour + 23) % 24 }), hourUp: () => set({ hour: (s.hour + 1) % 24 }),
    marginText: s.margin === 1 ? "1 punto" : s.margin + " puntos",
    marginDown: () => set({ margin: clamp(s.margin - 1, 0, 20) }), marginUp: () => set({ margin: clamp(s.margin + 1, 0, 20) }),
    transparency: s.alerts !== "off",
    saved: !!s.saved, save: () => this.setState({ saved: true }), reset: () => this.setState(Object.assign({}, DEF, { saved: false }))
  };
}''')

aten = page("Requiere atención", (1280,960), f'''
<div class="con">{side("Requiere atención")}
  <div class="main">
    {TOP("Requiere atención")}
    <div style="margin-top:16px;display:flex;gap:10px;"><div class="seg"><button aria-pressed="false">7 d</button><button aria-pressed="true">30 d</button><button aria-pressed="false">Piloto</button></div>
      <div class="seg"><button aria-pressed="false">Todos los equipos ⌄</button></div></div>
    <hr class="hr">
    <div class="iris"><div class="av" style="width:28px;height:28px;"></div><div><div class="eyebrow">IRIS</div>
      <p class="reading" style="margin-top:6px;">4 personas requieren acción: 3 por lo que respondieron o no hicieron tras volver, 1 por predicción.<br>3 personas tienen temas por repasar; 2 aún no regresan.</p></div></div>
    <div class="kpis" style="margin-top:20px;">
      <div class="kpi"><div class="eyebrow">ACCIÓN</div><div class="big" style="color:var(--orange);">4</div><div class="muted">correo enviado a 3 supervisores hoy</div></div>
      <div class="kpi"><div class="eyebrow">REPASO</div><div class="big">3</div><div class="muted">temas obligatorios por refrescar</div></div>
      <div class="kpi"><div class="eyebrow">AÚN NO REGRESAN</div><div class="big">2</div><div class="muted">en descanso o pausa</div></div>
    </div>
    <div style="margin-top:20px;display:flex;justify-content:space-between;align-items:center;">
      <div class="seg" role="tablist" aria-label="Filtrar por estado"><sc-for list="{{{{ tabs }}}}" as="t" hint-placeholder-count="3"><button role="tab" aria-pressed="{{{{ t.on }}}}" onClick="{{{{ t.pick }}}}">{{{{ t.label }}}}</button></sc-for></div>
      <span class="foot">Alertas: Todo · Gracia 2 días · Temas obligatorios · <a href="Preparacion.dc.html" style="color:var(--ink-soft);">Cambiar en Preparación</a></span>
    </div>
    <table class="t" style="margin-top:12px;">
      <thead><tr><th>Persona</th><th>Equipo</th><th>Tema</th><th>Estado</th><th>Motivo</th><th>Regreso</th></tr></thead>
      <tbody><sc-for list="{{{{ rows }}}}" as="r" hint-placeholder-count="7"><tr>
        <td style="font-weight:600;">{{{{ r.name }}}}</td><td class="muted" style="font-size:12.5px;">{{{{ r.team }}}}</td><td>{{{{ r.topicname }}}}</td>
        <td><span class="{{{{ r.cls }}}}" style="cursor:default;">{{{{ r.estado }}}}</span></td>
        <td style="color:var(--ink-dim);line-height:1.45;">{{{{ r.motivo }}}}</td>
        <td style="white-space:nowrap;font-family:var(--mono);font-size:12px;">{{{{ r.day }}}}<span style="display:block;font-family:var(--body);font-size:11px;color:var(--mut);">{{{{ r.ago }}}}</span></td>
      </tr></sc-for></tbody>
    </table>
    <p class="foot" style="margin-top:10px;">Orden: primero «Acción», luego por día de regreso (los que aún no regresan, al final). Solo respuestas: las conversaciones con IRIS nunca se usan aquí. Nombres ficticios.</p>
  </div>
</div>''', r'''renderVals() {
  const rowsAll = [
    { name: "Operador A. Quispe", team: "Operaciones Pisco", topicname: "Bloqueo y etiquetado (LOTO)", upkeep: "action", reason: "c", returnday: "2026-11-26" },
    { name: "Operadora L. Mamani", team: "Mantenimiento", topicname: "Ciberseguridad", upkeep: "action", reason: "b", returnday: "2026-11-27" },
    { name: "Técnico R. Huamán", team: "Mantenimiento", topicname: "Manejo de materiales peligrosos", upkeep: "action", reason: "a", returnday: "2026-11-28" },
    { name: "Operador J. Condori", team: "Operaciones Pisco", topicname: "Espacios confinados", upkeep: "action", reason: "d", returnday: null },
    { name: "Operadora C. Flores", team: "Administración Lima", topicname: "Ciberseguridad", upkeep: "review", reason: "freshness", returnday: "2026-11-25" },
    { name: "Operador M. Ticona", team: "Operaciones Pisco", topicname: "Primeros auxilios", upkeep: "review", reason: "freshness", returnday: "2026-11-29" },
    { name: "Operador P. Choque", team: "Mantenimiento", topicname: "Bloqueo y etiquetado (LOTO)", upkeep: "review", reason: "freshness", returnday: null }];
  const MOTIVO = { a: "Respuestas incorrectas desde su regreso", b: "No hizo el repaso a 2 días de volver", c: "Respuesta segura pero incorrecta en tema crítico", d: "Necesita repaso y su turno empieza mañana", freshness: "Necesita repaso" };
  const MESES = ["ene","feb","mar","abr","may","jun","jul","ago","sep","oct","nov","dic"];
  const today = Date.UTC(2026, 10, 30);
  const f = (this.state && this.state.filter) || "all";
  const n = (k) => rowsAll.filter(r => k === "all" || r.upkeep === k).length;
  return {
    tabs: [["all","Todos"],["action","Acción"],["review","Repaso"]].map(([k,l]) => ({ label: l + " " + n(k), on: f === k, pick: () => this.setState({ filter: k }) })),
    rows: rowsAll.filter(r => f === "all" || r.upkeep === f).map(r => {
      let day = "—", ago = "aún no regresa";
      if (r.returnday) { const [y,m,d] = r.returnday.split("-").map(Number); const k = Math.round((today - Date.UTC(y,m-1,d)) / 86400000);
        day = d + " " + MESES[m-1]; ago = k === 0 ? "hoy" : k === 1 ? "hace 1 día" : "hace " + k + " días"; }
      const act = r.upkeep === "action";
      return { name: r.name, team: r.team, topicname: r.topicname, day, ago, estado: act ? "Acción" : "Repaso", cls: "pill " + (act ? "p-red" : "p-amber"), motivo: MOTIVO[r.reason] };
    })
  };
}''')

# supervisor email digest, in the real TestU email shell (TestULearningModule.emailShell)
rows = [("Operador A. Quispe","Bloqueo y etiquetado (LOTO)","Respuesta segura pero incorrecta en tema crítico"),
        ("Operadora L. Mamani","Ciberseguridad","No hizo el repaso a 2 días de volver"),
        ("Técnico R. Huamán","Manejo de materiales peligrosos","Respuestas incorrectas desde su regreso")]
trs = "".join(f'<div style="padding:12px 0;border-top:1px solid var(--line);"><div style="font-weight:600;font-size:15px;color:var(--ink);">{a}</div><div style="font-size:14px;color:var(--ink-soft);margin-top:2px;">{b}</div><div style="font-size:13px;color:var(--mut);margin-top:2px;">{c}</div></div>' for a,b,c in rows)
correo = page("Correo al supervisor", (560,940), f'''
<div style="background:var(--bg);padding:32px 40px;font-family:var(--body);color:var(--ink);min-height:100%;">
  <div style="max-width:480px;margin:0 auto;">
    <div class="note" style="color:var(--mut);margin-bottom:10px;font-size:12px;">Asunto: <b style="color:var(--ink);">3 personas de Mantenimiento requieren acción</b></div>
    <div style="background:var(--card);border:1px solid var(--line);border-radius:14px;padding:32px 28px;">
      <div style="display:flex;gap:12px;align-items:center;margin-bottom:28px;"><div class="av" style="width:44px;height:44px;"></div>
        <div><div style="font-size:15px;font-weight:600;">IRIS</div><div style="font:500 11px var(--mono);letter-spacing:.12em;color:var(--mut);padding-top:3px;">PREPARACIÓN DEL EQUIPO</div></div></div>
      <h1 style="margin:0 0 18px;font:700 24px/1.25 var(--display);letter-spacing:-0.01em;">3 personas requieren acción hoy</h1>
      <p style="margin:0 0 16px;font-size:16px;line-height:1.6;color:var(--ink-soft);">Hola, Rosa:</p>
      <p style="margin:0 0 12px;font-size:16px;line-height:1.6;color:var(--ink-soft);">Estas personas de tu Unidad volvieron de su descanso y sus respuestas muestran que olvidaron algo importante, o no hicieron su repaso.</p>
      <div style="margin:4px 0 20px;">{trs}</div>
      <a class="cta" href="Atencion.dc.html" style="padding:15px 20px;font-size:15px;font-weight:700;letter-spacing:.05em;border-radius:8px;">Ver en la consola</a>
      <p style="margin:24px 0 0;font-size:16px;line-height:1.6;color:var(--ink-soft);">Una conversación corta suele bastar. IRIS ya les preparó el repaso.</p>
      <p style="margin:4px 0 0;font-size:15px;font-weight:600;">IRIS</p>
    </div>
    <p style="padding:20px 8px 0;font-size:12px;line-height:1.55;color:var(--faint);margin:0;">Recibes este correo porque eres responsable de la Unidad Mantenimiento en TestU. Solo incluye respuestas, nunca conversaciones con IRIS. Tu empresa lo activa en Consola › Preparación.</p>
  </div>
</div>''')
for n, h in [("Preparacion", prep), ("Atencion", aten), ("Correo", correo)]:
    open(f"{OUT}/{n}.dc.html", "w").write(h)
print("ok")
