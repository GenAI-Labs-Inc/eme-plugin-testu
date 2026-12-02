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
