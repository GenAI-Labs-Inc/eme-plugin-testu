# Correo diario al supervisor (Preparación del equipo)

Fuente: docs/prototypes/forgetting/gen_con.py, bloque `correo`. Implementado en SupervisorDigest.content (texto idéntico). Singular entre paréntesis cuando N = 1.

- Asunto: `N personas de <Unidad> requieren acción` (`1 persona de <Unidad> requiere acción`)
- Encabezado superior: `<tutor>` / `PREPARACIÓN DEL EQUIPO`
- Título: `N personas requieren acción hoy` (`1 persona requiere acción hoy`)
- `Hola, <Nombre>:`
- `Estas personas de tu Unidad volvieron de su descanso y sus respuestas muestran que olvidaron algo importante, o no hicieron su repaso.` (`Esta persona de tu Unidad volvió de su descanso y sus respuestas muestran que olvidó algo importante, o no hizo su repaso.`)
- Por persona: nombre, tema, motivo:
  - a: Respuestas incorrectas desde su regreso
  - b: No hizo el repaso a 2 días de volver
  - c: Respuesta segura pero incorrecta en tema crítico
  - d: Necesita repaso y su turno empieza mañana
- Botón: `Ver en la consola` (abre «Requiere atención»)
- `Una conversación corta suele bastar. <tutor> ya les preparó el repaso.` (`ya le preparó`)
- Pie: `Recibes este correo porque eres responsable de la Unidad <Unidad> en TestU. Solo incluye respuestas, nunca conversaciones con <tutor>. Tu empresa lo activa en Consola › Preparación.`

El nombre del tutor (IRIS en Minsur) sale de la persona de la organización, nunca fijo. Con varias Unidades: «tus Unidades» / «las Unidades A, B».

# Aviso antes del turno (nudge a la persona)

Fuente: docs/prototypes/forgetting/gen_app.py (`aviso`) y gen_con.py (fila «Aviso antes del turno»). Implementado en PreshiftNudge. Se envía en el último día de descanso o pausa, a la hora de la empresa (por defecto 18:00, hora de la persona), solo si algún tema obligatorio no está «Al día». Uno por persona y día: notificación y correo juntos.

- Notificación (no nombra temas): `Mañana vuelves al turno: 5 minutos para ponerte al día.` (título: nombre del tutor; al tocarla abre Hoy)
- Correo (sin pantalla en el prototipo; mismo molde que el Desafío diario):
  - Asunto: `Mañana vuelves al turno: 5 minutos para ponerte al día`
  - Encabezado superior: `<tutor>` / `ANTES DEL TURNO`
  - Título: `Mañana vuelves al turno: 5 minutos para ponerte al día.`
  - `Hola, <Nombre>:`
  - `Estos temas de tu puesto conviene repasarlos antes de volver:` (`Este tema de tu puesto conviene repasarlo antes de volver:`)
  - Por tema: nombre y estado (`Conviene repasar` | `Necesita repaso`); sin porcentajes ni conteos
  - Botón: `Ponerme al día` (abre Hoy)
  - `Cinco minutos hoy y mañana arrancas con ventaja.` + firma `<tutor>`
  - Pie: `Recibes este correo porque mañana vuelves al turno y tienes temas de tu puesto por repasar. Tu empresa lo activa en TestU.`
- Nunca contenido de chats con el tutor. El nombre del tutor sale de la persona de la organización.
