#!/usr/bin/env python3
"""Demo org for every console and learner screen: a Minsur replica (units San Rafael, Pisco, Pucamarca, Mina Justa, Lima
corporativo and their sub-teams, ~90 people with job profiles and illustrated avatars), 12 weeks of learning on the
catalog's REAL topics, subtopics and questions, daily-challenge streaks, badges, evaluations and certifications, IRIS asks,
question conversations, topic reviews (Reseñas), reports, corrections and notifications.

    python3 tools/seed_demo.py                 seed (idempotent: same ids every run)
    python3 tools/seed_demo.py --wipe          remove everything it created
    python3 tools/seed_demo.py --days 84 --people 91 --no-recompute
    python3 tools/seed_demo.py --twin diego@testu.co   the showcase's rows go to that real account instead (moved to
                                                       its team, ids prefixed demo-twin- so --wipe removes them;
                                                       the account itself is never created, renamed or deleted)

Showcase learner: demo.01@testu.local (supervisor de mina, San Rafael): a streak, badges, DDHH certified, Ciberseguridad
evaluation available, recent IRIS chats and colleagues' replies. Sign in with a code: sendusercode.json, then read
`securitycode` from ES _all/templogincode (see tools/eme_login.sh).

Every row it writes is marked: ids start with `demo-`, users are `demo.NN@testu.local`, teams `demo*`, job profiles are the
names in ROLES. --wipe deletes exactly those (plus the derived rows of those users, their avatar files and badges).
Real learners' data is never touched.

Refuses non-localhost hosts unless DEMO_REMOTE=yes is set, because on a live pilot catalog the demo cohort
lands in the same org-wide totals as the real one. Run it from the server's shell (localhost there), or
against a copy.

Signs in with a one-time code as DEMO_ADMIN (default admin.check@testu.local, a local administrator): the code is read
from the local index. Rows go straight into Elasticsearch; users, teams and job profiles go through the personas
endpoints so the profiles, roles and settingsgroups exist the way the app expects. Then recompute.json builds mastery,
the per-day mastery history the forecast fits, the daily rollups and the IRIS question table.
"""
import datetime
import hashlib
import json
import os
import random
import sys
import time
import urllib.error
import urllib.request
from http.cookiejar import CookieJar
from urllib.parse import quote, urlparse

BASE = os.environ.get("EME_BASE", "http://localhost:8080/site/mediadb")
ES = os.environ.get("ES", "http://localhost:9200/site_catalog")
if os.environ.get("DEMO_REMOTE") != "yes":
    for _u in (BASE, ES):
        if urlparse(_u).hostname not in ("localhost", "127.0.0.1"):
            sys.exit(f"refusing non-local host {_u} (set DEMO_REMOTE=yes if you really mean it)")
ADMIN = os.environ.get("DEMO_ADMIN", "admin.check@testu.local")
SERVER_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "../../.."))   # eme-server-minsur
CATALOG = os.environ.get("DEMO_CATALOG", "site/catalog")
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import demo_avatars  # noqa: E402
ES_ROOT, ES_INDEX = ES.rsplit("/", 1)

ARGS = sys.argv[1:]
WIPE = "--wipe" in ARGS
NO_RECOMPUTE = "--no-recompute" in ARGS


def arg(name, default):
    return int(ARGS[ARGS.index(name) + 1]) if name in ARGS else default


TWIN = ARGS[ARGS.index("--twin") + 1] if "--twin" in ARGS else None   # a real account that takes over the showcase's rows
DAYS = arg("--days", 84)
PEOPLE = arg("--people", 91)
random.seed(2026)

# ---------------------------------------------------------------- http
opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(CookieJar()))


def call(url, data=None, content_type="application/json", timeout=180):
    req = urllib.request.Request(url, data=data, method="POST" if data is not None else "GET")
    if data is not None:
        req.add_header("Content-Type", content_type)
    try:
        with opener.open(req, timeout=timeout) as resp:
            return resp.status, resp.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()


def form(url, **fields):
    body = "&".join(f"{k}={quote(str(v))}" for k, v in fields.items()).encode()
    return call(url, body, "application/x-www-form-urlencoded")


def must(what, result):
    status, body = result
    if status // 100 != 2:
        sys.exit(f"{what} failed: HTTP {status} {body[:300]!r}")
    return body


def login():
    """Code sign-in (no passwords upstream): ask for a code, read it from the local index, redeem it. Other scripts may
    sign the same admin in at the same moment and burn the code, so it retries."""
    for attempt in range(5):
        must("sendusercode", form(f"{BASE}/services/authentication/sendusercode.json", email=ADMIN))
        call(f"{ES_ROOT}/_refresh", b"")
        q = json.dumps({"size": 1, "sort": [{"date": "desc"}], "query": {"match_phrase": {"email": ADMIN}}}).encode()
        status, raw = call(f"{ES_ROOT}/_all/templogincode/_search", q)
        hits = json.loads(raw)["hits"]["hits"] if status // 100 == 2 else []
        if hits:
            body = call(f"{BASE}/services/authentication/login.json",
                        json.dumps({"id": ADMIN, "templogincode": hits[0]["_source"]["securitycode"]}).encode())[1]
            try:
                if json.loads(body)["response"]["status"] == "ok":
                    return
            except (ValueError, KeyError):
                pass
        time.sleep(2 + attempt * 2)
    sys.exit(f"code sign-in failed for {ADMIN}")


def read_users():
    return json.loads(must("users.json", call(f"{BASE}/services/testu/personas/users.json"))).get("users", [])


def es_search(entity, body):
    status, raw = call(f"{ES}/{entity}/_search", json.dumps(body).encode())
    if status // 100 != 2:
        sys.exit(f"ES search {entity} failed: {status} {raw!r}")
    return json.loads(raw)


def es_scan(entity, source):
    """Every row of a type, `_id` + the requested `_source` fields, through the scroll API (ES 2.x)."""
    status, raw = call(f"{ES}/{entity}/_search?scroll=2m",
                       json.dumps({"size": 2000, "query": {"match_all": {}}, "_source": source}).encode())
    if status // 100 != 2:
        sys.exit(f"ES scan {entity} failed: {status} {raw!r}")
    res = json.loads(raw)
    while res["hits"]["hits"]:
        for h in res["hits"]["hits"]:
            yield h
        status, raw = call(f"{ES_ROOT}/_search/scroll", json.dumps({"scroll": "2m", "scroll_id": res["_scroll_id"]}).encode())
        if status // 100 != 2:
            break
        res = json.loads(raw)


def es_bulk(lines):
    for i in range(0, len(lines), 1000):
        payload = "".join(
            json.dumps(a) + "\n" + ("" if s is None else json.dumps(s, ensure_ascii=False) + "\n")
            for a, s in lines[i:i + 1000]
        ).encode()
        status, raw = call(f"{ES}/_bulk", payload, "application/x-ndjson")
        if status // 100 != 2:
            sys.exit(f"ES bulk failed: {status} {raw!r}")
        res = json.loads(raw)
        if res.get("errors"):
            bad = [it for it in res["items"] if list(it.values())[0].get("error")][:3]
            sys.exit(f"ES bulk errors: {json.dumps(bad)[:800]}")
    call(f"{ES}/_refresh", b"")


def cluster_name():
    status, raw = call(f"{ES_ROOT}/")
    return json.loads(raw).get("cluster_name", "entermedia-testcluster") if status // 100 == 2 else "entermedia-testcluster"


def iso(dt):
    """Naive local datetime -> yyyy-MM-dd'T'HH:mm:ss.SSSZ (a date without millis parses as null server-side)."""
    return dt.astimezone(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.%f")[:-3] + "Z"


def hexid(*parts):
    return hashlib.md5("|".join(str(p) for p in parts).encode()).hexdigest()


# ---------------------------------------------------------------- cohort
# Minsur replica: (id, name, parent, location, costcenter, lat, lon). Units are parents, people sit in the sub-teams.
TEAMS = [
    ("demosr", "Unidad Minera San Rafael", "", "Puno", "CC-3100", -14.23, -70.32),
    ("demosrops", "San Rafael · Operaciones Mina", "demosr", "Puno", "CC-3110", -14.23, -70.32),
    ("demosrpla", "San Rafael · Planta Concentradora", "demosr", "Puno", "CC-3120", -14.23, -70.32),
    ("demosrmant", "San Rafael · Mantenimiento", "demosr", "Puno", "CC-3130", -14.23, -70.32),
    ("demosrseg", "San Rafael · Seguridad y Salud", "demosr", "Puno", "CC-3140", -14.23, -70.32),
    ("demopisco", "Fundición y Refinería Pisco", "", "Ica", "CC-2200", -13.80, -76.25),
    ("demopisfun", "Pisco · Fundición", "demopisco", "Ica", "CC-2210", -13.80, -76.25),
    ("demopisref", "Pisco · Refinería", "demopisco", "Ica", "CC-2220", -13.80, -76.25),
    ("demopismant", "Pisco · Mantenimiento", "demopisco", "Ica", "CC-2230", -13.80, -76.25),
    ("demopuca", "Unidad Minera Pucamarca", "", "Tacna", "CC-3300", -17.60, -69.90),
    ("demopucaops", "Pucamarca · Operaciones", "demopuca", "Tacna", "CC-3310", -17.60, -69.90),
    ("demopucaseg", "Pucamarca · Seguridad y Medio Ambiente", "demopuca", "Tacna", "CC-3320", -17.60, -69.90),
    ("demomj", "Mina Justa · Marcobre", "", "Ica", "CC-3500", -15.17, -75.13),
    ("demomjops", "Mina Justa · Operaciones", "demomj", "Ica", "CC-3510", -15.17, -75.13),
    ("demomjmant", "Mina Justa · Mantenimiento", "demomj", "Ica", "CC-3520", -15.17, -75.13),
    ("demolima", "Lima Corporativo", "", "Lima", "CC-1000", -12.09, -77.03),
    ("demolimafin", "Lima · Finanzas", "demolima", "Lima", "CC-1010", -12.09, -77.03),
    ("demolimarrhh", "Lima · RR.HH.", "demolima", "Lima", "CC-1020", -12.09, -77.03),
    ("demolimati", "Lima · TI", "demolima", "Lima", "CC-1030", -12.09, -77.03),
    ("demolimaleg", "Lima · Legal y Cumplimiento", "demolima", "Lima", "CC-1040", -12.09, -77.03),
]
OLD_TEAMS = ["demosra", "demosrb", "demoraura", "demomant", "demoadm", "demoops"]   # earlier versions of this script

# (team, job title, count, console role); the first "manager" of a team manages it. Field roles wear a hard hat.
ROSTER = [
    ("demosrops", "Supervisor de mina", 1, "users"),          # n=1: the showcase learner
    ("demolimarrhh", "Especialista de capacitación", 1, "training"),   # n=2: corrects questions, answers threads
    ("demosr", "Gerente de unidad", 1, "manager"),
    ("demosrops", "Supervisor de mina", 1, "manager"),
    ("demosrops", "Operador de equipo pesado", 6, "users"),
    ("demosrops", "Perforista", 3, "users"),
    ("demosrpla", "Supervisor de planta", 1, "manager"),
    ("demosrpla", "Operador de planta", 6, "users"),
    ("demosrmant", "Jefe de mantenimiento", 1, "manager"),
    ("demosrmant", "Técnico de mantenimiento", 5, "users"),
    ("demosrseg", "Jefe de seguridad", 1, "manager"),
    ("demosrseg", "Supervisor de seguridad", 2, "users"),
    ("demopisco", "Gerente de unidad", 1, "manager"),
    ("demopisfun", "Supervisor de fundición", 1, "manager"),
    ("demopisfun", "Operador de fundición", 6, "users"),
    ("demopisref", "Supervisor de refinería", 1, "manager"),
    ("demopisref", "Operador de refinería", 4, "users"),
    ("demopismant", "Jefe de mantenimiento", 1, "manager"),
    ("demopismant", "Técnico de mantenimiento", 4, "users"),
    ("demopuca", "Gerente de unidad", 1, "manager"),
    ("demopucaops", "Supervisor de mina", 1, "manager"),
    ("demopucaops", "Operador de equipo pesado", 5, "users"),
    ("demopucaops", "Operador de planta", 3, "users"),
    ("demopucaseg", "Jefe de seguridad", 1, "manager"),
    ("demopucaseg", "Especialista ambiental", 2, "users"),
    ("demomj", "Gerente de unidad", 1, "manager"),
    ("demomjops", "Supervisor de mina", 1, "manager"),
    ("demomjops", "Operador de equipo pesado", 5, "users"),
    ("demomjops", "Operador de planta", 3, "users"),
    ("demomjmant", "Jefe de mantenimiento", 1, "manager"),
    ("demomjmant", "Técnico de mantenimiento", 3, "users"),
    ("demolimafin", "Jefe de finanzas", 1, "manager"),
    ("demolimafin", "Analista de finanzas", 4, "users"),
    ("demolimarrhh", "Jefe de RR.HH.", 1, "manager"),
    ("demolimarrhh", "Analista de RR.HH.", 2, "users"),
    ("demolimati", "Jefe de TI", 1, "manager"),
    ("demolimati", "Analista de ciberseguridad", 1, "users"),
    ("demolimati", "Analista de TI", 3, "users"),
    ("demolimaleg", "Gerente legal", 1, "manager"),
    ("demolimaleg", "Abogado de cumplimiento", 2, "users"),
    ("demolimaleg", "Oficial de relaciones comunitarias", 1, "users"),
]
FIELD = ("Operador", "Perforista", "Técnico", "Supervisor de mina", "Supervisor de planta", "Supervisor de seguridad",
         "Supervisor de fundición", "Supervisor de refinería", "Jefe de seguridad", "Jefe de mantenimiento", "Especialista ambiental")
ROLES = sorted({title for _, title, _, _ in ROSTER})   # one job profile per title (wipe deletes exactly these names)

FIRST_M = ["Luis", "Carlos", "Jorge", "Pedro", "Miguel", "Raúl", "Iván", "Diego", "Óscar", "Bruno", "Andrés", "Aldo",
           "Elías", "Jhon", "Wilber", "Édgar", "Percy", "Néstor", "Hugo", "Alonso", "Julio", "Efraín", "César", "Wilmer",
           "Rubén", "Fredy", "Adolfo", "Javier", "Víctor", "Manuel", "Juan Carlos", "José Luis", "Walter", "Teófilo",
           "Abel", "Gustavo", "Ronald", "Freddy", "Hernán", "Marco"]
FIRST_F = ["Ana", "Rosa", "Marta", "Elena", "Sofía", "Lucía", "Paula", "Karina", "Fiorella", "Milagros", "Claudia",
           "Sandra", "Nadia", "María", "Karla", "Yesenia", "Rocío", "Liz", "Gloria", "Vanessa", "Ruth", "Mirian", "Tania",
           "Beatriz", "Nataly", "Ángela", "Delia", "Katia", "Silvia", "Gabriela", "Patricia", "Carmen", "Jacqueline",
           "Maribel", "Flor", "Roxana", "Lourdes", "Verónica"]
LAST = ["Quispe", "Mamani", "Huamán", "Ticona", "Chura", "Apaza", "Ccama", "Yupanqui", "Vargas", "Chávez", "Paredes",
        "Sánchez", "Ramos", "Castillo", "Rojas", "Salazar", "Flores", "Peralta", "Cárdenas", "Zegarra", "Navarro",
        "Huanca", "Vilca", "Condori", "Choque", "Cutipa", "Mendoza", "Pari", "Arias", "Villanueva", "Calla", "Machaca",
        "Colque", "Taipe", "Sucari", "Ordóñez", "Zapana", "Gutiérrez", "Torres", "Espinoza", "Cáceres", "Aguilar"]
SHOWCASE = 1
TRAINER = 2


def _people():
    r = random.Random(1990)
    rows, seen = [], set()
    for team, title, count, role in ROSTER:
        for _ in range(count):
            n = len(rows) + 1
            # field crews skew male, corporate is balanced: roughly Minsur's mix
            female = r.random() < (0.22 if title.startswith(FIELD) else 0.5)
            if n == SHOWCASE:
                first, last, female = "Renzo", "Huamán Quispe", False
            elif n == TRAINER:
                first, last, female = "Carla", "Paredes Ticona", True
            else:
                while True:
                    first = r.choice(FIRST_F if female else FIRST_M)
                    last = " ".join(r.sample(LAST, 2))
                    if (first, last) not in seen:
                        break
            seen.add((first, last))
            rows.append(dict(first=first, last=last, gender="f" if female else "m", team=team, title=title, role=role,
                             field=title.startswith(FIELD)))
    return rows


PERSON = _people()
PEOPLE = min(PEOPLE, len(PERSON))
MANAGES = {}
for _n, _p in enumerate(PERSON[:PEOPLE], 1):
    if _p["role"] == "manager":
        MANAGES.setdefault(_p["team"], _n)
STAFF = {n: (p["role"], p["team"]) for n, p in enumerate(PERSON[:PEOPLE], 1)
         if p["role"] == "training" or p["title"] in ("Jefe de seguridad", "Jefe de RR.HH.")}


def email(n):
    return f"demo.{n:02d}@testu.local"


def name_of(n):
    p = PERSON[n - 1]
    return p["first"], p["last"]


def first_of(n):
    return name_of(n)[0]


def team_of(n):
    return PERSON[n - 1]["team"]


# Growth profile: accuracy start -> end over the person's active span; how much of the span they use.
PROFILES = {
    "fast":    (0.45, 0.98, 1.00),
    "steady":  (0.35, 0.90, 1.00),
    "late":    (0.30, 0.80, 0.60),   # starts in the second half, still climbing
    "slow":    (0.25, 0.62, 1.00),
    "stuck":   (0.30, 0.42, 1.00),   # confident and wrong: misconceptions
    "lapsed":  (0.40, 0.75, 0.45),   # active early, nothing in the last weeks
    "idle":    (0, 0, 0),
}
PROFILE_MIX = ["fast"] * 9 + ["steady"] * 20 + ["late"] * 6 + ["slow"] * 5 + ["stuck"] * 3 + ["lapsed"] * 3 + ["idle"] * 2
# consecutive daily challenges ending yesterday, by profile
STREAKS = {"fast": [7, 10, 14, 21, 30], "steady": [0, 3, 5, 6, 8, 12], "late": [2, 3, 5, 8], "slow": [0, 0, 2, 3],
           "stuck": [0, 2, 4], "lapsed": [0], "idle": [0]}


def profile_of(n):
    if n == SHOWCASE:
        return "steady"
    if n == TRAINER or PERSON[n - 1]["title"] == "Gerente de unidad" and n % 2:
        return "idle"
    return PROFILE_MIX[(n * 13) % len(PROFILE_MIX)]


CONF = ["noidea", "notsure", "mostlysure", "confident"]


def confidence(ok, profile, acc):
    if profile == "stuck":
        return random.choices(CONF, [0.05, 0.10, 0.35, 0.50])[0]
    if ok:
        return random.choices(CONF, [0.02, 0.10 * (1 - acc), 0.25, 0.65 * acc + 0.1])[0]
    return random.choices(CONF, [0.30, 0.42, 0.20, 0.08])[0]


# ---------------------------------------------------------------- text
IRIS_QUESTIONS = [
    "En «{sec}», ¿cuál es la diferencia práctica entre {kw}?",
    "¿Qué hago si en campo no puedo cumplir lo que dice «{sec}»?",
    "¿Esto aplica igual para contratistas y personal propio?",
    "¿Dónde encuentro el PETS que respalda la pregunta sobre {kw}?",
    "No entiendo por qué la respuesta correcta es la que indica. ¿Me lo explicas con un ejemplo?",
    "¿Cada cuánto se revisa lo que dice «{sec}»?",
    "¿Quién autoriza en la práctica lo que describe esta sección?",
    "¿Qué pasa si detecto una desviación de {kw} y el supervisor no está?",
    "¿Puedes resumirme «{sec}» en tres puntos?",
    "¿Cuál es el error más común en {kw}?",
]
IRIS_REPLIES = [
    "Según el material del curso, {kw}. La sección «{sec}» lo desarrolla con el procedimiento paso a paso.",
    "Aplica a todo el personal que interviene, contratistas incluidos: la política no distingue por vínculo laboral.",
    "Si no puedes cumplirlo en campo, detén la tarea y comunícalo por el canal formal antes de continuar.",
    "La revisión es periódica y cada versión reemplaza a la anterior; la vigente es la que cita la pregunta.",
    "En tres puntos: identificar, controlar y verificar. Cada uno tiene responsables definidos en la sección.",
    "El error más frecuente es asumir en lugar de verificar. La sección insiste en la confirmación antes de actuar.",
]
CITATION = " [{tut}, p. {page}]"

LEARNER_COMMENTS = [
    "Sobre «{q}»: en mi guardia lo hacemos distinto, ¿cuál es el estándar vigente?",
    "No me queda clara la opción {opt}. ¿Alguien me explica por qué no aplica?",
    "Confirmado con el supervisor: es como dice la explicación. Gracias.",
    "Esta pregunta me salió dos veces en el reto diario y las dos me confundí con la {opt}.",
    "¿Este procedimiento aplica también para contratistas?",
    "Muy útil la fuente citada, la busqué y está en la página que indica.",
    "Creo que la respuesta cambió con la última versión del estándar, ¿pueden revisar?",
    "Buen ejemplo el de la explicación. Se entiende mejor que en la charla de cinco minutos.",
    "@{staff} ¿podemos ver esto en la reunión de seguridad del lunes?",
    "Lo que dice la explicación coincide con el video de inducción.",
    "Me equivoqué por leer rápido. La clave está en «{kw}».",
    "¿Hay un formato para registrar esto en campo o solo se comunica por radio?",
    "A mí también me pasó, {peer}. Lo importante es la parte de «{kw}».",
    "Gracias, ya lo vi.",
    "Pregunta bien planteada, pero la imagen no ayuda mucho.",
]
STAFF_REPLIES = [
    "Buena observación, {first}. El estándar vigente es el que indica la explicación; si en tu guardia se hace distinto, avísame y lo revisamos con el supervisor.",
    "Aplica a todos, contratistas incluidos. Está en las cláusulas del contrato y en el procedimiento.",
    "Lo llevo a la reunión del lunes. Gracias por levantarlo.",
    "Correcto, {first}. La clave es exactamente esa: «{kw}».",
    "Lo revisamos con contenidos: la fuente citada es la vigente. Si encuentras una versión más nueva, repórtala desde la pregunta.",
    "Gracias, {first}. Comparto tu comentario con el equipo de capacitación.",
    "Sí, se registra en el formato de campo y además se comunica por radio. Las dos cosas.",
]
TUTOR_REPLIES = [
    "Según el material del curso, {kw}. La explicación de la pregunta lo desarrolla con la fuente citada.",
    "Buena pregunta, {first}. La respuesta correcta se apoya en «{kw}»; la opción {opt} describe una práctica que el procedimiento descarta.",
]
TUTORIAL_COMMENTS = [
    "Muy útil este tutorial, más así por favor.",
    "Sugerencia: agregar un caso real de nuestra unidad en la sección {sec}.",
    "¿Habrá versión en quechua para el personal de superficie?",
    "Terminé el módulo. Las preguntas de {sec} son las más difíciles.",
    "Lo hice en los descansos de la guardia, diez minutos al día y se avanza bastante.",
    "Las explicaciones con la fuente citada ayudan mucho. IRIS responde rápido.",
    "Recomendado para todo el equipo. Lo vamos a revisar en la charla de cinco minutos.",
    "Me gustó que el reto diario repita lo que fallé la semana anterior.",
]
# Reseñas per topic (matched on the topic name): what colleagues say about the course itself
REVIEWS = {
    "ciber": [
        "Después del módulo de phishing reporté dos correos sospechosos en una semana. Muy práctico.",
        "No sabía que la clave del Wi-Fi del campamento no debe usarse para el correo corporativo. Buen tema.",
        "Lo de las contraseñas largas en vez de complicadas me cambió la forma de crearlas.",
        "La sección {sec} debería ser obligatoria para quien usa la laptop en campo.",
        "Muy claro el ejemplo del USB encontrado en el estacionamiento. En planta pasa más de lo que creemos.",
        "Ahora reviso el remitente completo antes de abrir adjuntos. Gracias, equipo de TI.",
        "Buen curso. Me gustaría un caso sobre llamadas falsas que piden datos de proveedores.",
        "Con IRIS resolví la duda sobre doble factor en el celular personal. Recomendado.",
    ],
    "derechos": [
        "Importante entender el rol de la empresa frente a las comunidades del entorno. Muy bien explicado.",
        "La sección {sec} aclara qué hacer si presencio una situación de abuso. Debería verla todo el personal.",
        "Me ayudó a entender los Principios Rectores y cómo aplican a nuestro trabajo diario en mina.",
        "Buen enfoque en contratistas: la debida diligencia también es responsabilidad nuestra.",
        "Lo comentamos en la reunión de seguridad: el canal de denuncias es confidencial y eso da confianza.",
        "Muy claro el caso de consulta previa. En Pucamarca lo vivimos de cerca.",
        "Sugiero agregar ejemplos de seguridad privada y uso proporcional de la fuerza.",
        "Pensé que era un tema solo legal, pero aplica a cada guardia. Buen curso.",
    ],
}
FLAG_NOTES = {
    "wrong": [
        "El estándar vigente dice otra cosa; la respuesta marcada como correcta ya no aplica.",
        "La opción {opt} también es válida según el procedimiento, no debería haber una sola correcta.",
        "En campo el valor es distinto al que indica la respuesta.",
    ],
    "unclear": [
        "La pregunta se puede leer de dos formas y las dos llevan a opciones distintas.",
        "Las opciones {opt} y {opt2} dicen casi lo mismo.",
        "No se entiende qué se pregunta hasta leer la explicación.",
    ],
    "outdated": [
        "Cita una versión anterior del estándar; hubo cambios este año.",
        "Desde el memo del mes pasado esto se hace distinto.",
    ],
    "other": ["La imagen no carga en Android.", "Hay un error de tipeo en la opción {opt}.", ""],
}
FIX_CHIPS = {
    "wrong": (["Respuesta correcta cambiada", "Explicación ampliada"], "La respuesta correcta ahora es {ok}; se amplió la explicación con la fuente vigente."),
    "unclear": (["Enunciado aclarado", "Opciones reescritas"], "Se reescribió el enunciado y se diferenciaron las opciones."),
    "outdated": (["Fuente actualizada", "Explicación ampliada"], "Se actualizó la cita a la versión vigente del estándar."),
    "other": (["Imagen corregida"], "Se reemplazó la imagen."),
}


def kw_of(q):
    words = (q.get("rationale") or q.get("question") or "").split()
    return " ".join(words[:6]).strip(" .,;:") if words else "el procedimiento"


def opts_of(q):
    return [l for l in "ABCDEF" if (q.get("option_" + l.lower()) or "").strip()]


def correct_of(q):
    c = (q.get("correctoption") or "A").strip().upper().replace("OPTION_", "")
    return c if c in "ABCDEF" and len(c) == 1 else "A"


# ---------------------------------------------------------------- content
def read_content():
    topics = {h["_id"]: h["_source"].get("name") or h["_id"]
              for h in es_scan("entitytopic", ["name"])}
    tutorials = {h["_id"]: (h["_source"].get("name") or h["_id"], h["_source"].get("entitytopic"))
                 for h in es_scan("entitytutorial", ["name", "entitytopic"])}
    sections = {}
    for h in es_scan("componentsection", ["name", "ordering", "playbackentityid", "playbackentitymoduleid"]):
        s = h["_source"]
        if s.get("playbackentitymoduleid") == "entitytutorial" and s.get("playbackentityid") in tutorials:
            sections[h["_id"]] = {"id": h["_id"], "name": s.get("name") or h["_id"], "ordering": int(s.get("ordering") or 0),
                                  "tutorial": s["playbackentityid"], "topic": tutorials[s["playbackentityid"]][1], "questions": []}
    slots = []
    for h in es_scan("componentcontent", ["componentsectionid", "questionid", "componenttype", "ordering"]):
        s = h["_source"]
        if s.get("componenttype") == "mcq" and s.get("questionid") and str(s.get("componentsectionid")) in sections:
            slots.append((str(s["componentsectionid"]), str(s["questionid"]), int(s.get("ordering") or 0), h["_id"]))
    questions = {}
    for h in es_scan("entityquestion", ["question", "option_a", "option_b", "option_c", "option_d", "option_e", "option_f",
                                         "correctoption", "rationale", "mcqcognitivelevel", "evaluationreserved"]):
        questions[h["_id"]] = h["_source"]
    seen = set()
    for sec, qid, ordering, cid in sorted(slots, key=lambda x: (x[0], x[2])):
        q = questions.get(qid)
        if not q or qid in seen or str(q.get("evaluationreserved")) == "true":
            continue
        if not (q.get("question") and q.get("option_a") and q.get("correctoption")):
            continue
        seen.add(qid)
        sections[sec]["questions"].append(qid)
    by_topic = {}
    for s in sorted(sections.values(), key=lambda s: (s["topic"] or "", s["ordering"])):
        if s["questions"] and s["topic"] in topics:
            by_topic.setdefault(s["topic"], []).append(s)
    if not by_topic:
        sys.exit("no topics with MCQ sections found -- is the catalog loaded?")
    print(f"content: {len(by_topic)} topics, {sum(len(v) for v in by_topic.values())} sections, {len(seen)} questions")
    return topics, tutorials, by_topic, questions


# ---------------------------------------------------------------- wipe
DEMO_TYPES = ["tutoranswer", "learningsession", "tutorexposure", "usageevent", "chatterbox", "chatterboxreaction",
              "questionflag", "learnernotification", "auditevent", "tutormastery", "tutormasteryday", "tutordaily",
              "tutorquestion", "subtopicunlock", "dailychallengeset", "learneronboarding", "learnerbadge",
              "evaluationattempt", "certification", "learnertarget", "streakprotector"]


def drop_demo_rows():
    deletes = []
    for entity in DEMO_TYPES:
        ids = [h["_id"] for h in es_scan(entity, ["user", "actor"])
               if h["_id"].startswith("demo-") or h["_id"].startswith("demo.")
               or str(h["_source"].get("user", "")).startswith("demo.")
               or str(h["_source"].get("actor", "")).startswith("demo.")]
        if ids:
            print(f"drop {entity}: {len(ids)}")
        deletes += [({"delete": {"_index": ES_INDEX, "_type": entity, "_id": i}}, None) for i in ids]
    if deletes:
        es_bulk(deletes)


def read_profiles():
    return json.loads(must("profiles.json", call(f"{BASE}/services/testu/personas/profiles.json")))


def wipe():
    login()
    drop_demo_rows()
    users = [u["id"] for u in read_users() if u["id"].startswith("demo.")]
    for uid in users:
        status, body = form(f"{BASE}/services/testu/personas/deleteuser.json", userid=uid)
        if status // 100 != 2:   # older server without deleteuser: disable instead
            must(f"setenabled {uid}", form(f"{BASE}/services/testu/personas/setenabled.json", userid=uid, enabled="false"))
        demo_avatars.remove_avatar(SERVER_ROOT, CATALOG, uid)
    print(f"wipe users: {len(users)} (and their avatars)")
    for tid in [t[0] for t in reversed(TEAMS)] + OLD_TEAMS:
        form(f"{BASE}/services/testu/personas/deleteteam.json", id=tid)
    print(f"wipe teams: {len(TEAMS)}")
    gone = [p["id"] for p in read_profiles()["profiles"] if p["name"] in ROLES]
    for pid in gone:
        must(f"deleteprofile {pid}", form(f"{BASE}/services/testu/personas/deleteprofile.json", id=pid))
    print(f"wipe job profiles: {len(gone)}")
    if not NO_RECOMPUTE:
        recompute_and_report(seeding=False)


# ---------------------------------------------------------------- people
def ensure_profiles():
    """One job profile per title, with the same requirement rows as `piloto` (evaluation + 12-month certification on
    every topic), minus the order gate so both topics are open from day one, kept after finishing (so certificates stay
    listed) and a 30-day renewal window (so "por vencer" shows)."""
    data = read_profiles()
    template = next((p["rows"] for p in data["profiles"] if p["id"] == "piloto"), None) or [
        {"topic": t["id"], "mandatory": True, "evaluationrequired": True, "validitymonths": 12} for t in data["topics"]]
    rows = [{k: r.get(k) for k in ("topic", "requiredlevel", "mandatory", "evaluationrequired", "validitymonths",
                                    "passpercent", "withindays")} | {"requiresprevious": False, "afterfinish": "keep", "renewalwindowdays": 30}
            for r in template]
    rows = [{k: v for k, v in r.items() if v is not None} for r in rows]
    have = {p["name"]: p["id"] for p in data["profiles"]}
    ids = {}
    for title in ROLES:
        body = must(f"saveprofile {title}", form(f"{BASE}/services/testu/personas/saveprofile.json", id=have.get(title, ""),
                                                 name=title, rows=json.dumps(rows)))
        ids[title] = have.get(title) or json.loads(body).get("id") or next(
            p["id"] for p in read_profiles()["profiles"] if p["name"] == title)
    return ids


def ensure_people():
    existing = {u["id"]: u for u in read_users()}
    for tid, name, parent, location, cc, _, _ in TEAMS:
        must(f"saveteam {tid}", form(f"{BASE}/services/testu/personas/saveteam.json", id=tid, name=name, parent=parent,
                                     manager="", location=location, costcenter=cc))
    profile_ids = ensure_profiles()
    created = 0
    for n in range(1, PEOPLE + 1):
        uid, (first, last), p = email(n), name_of(n), PERSON[n - 1]
        old = existing.get(uid)
        if old and (old.get("firstName"), old.get("lastName")) != (first, last):
            must(f"deleteuser {uid}", form(f"{BASE}/services/testu/personas/deleteuser.json", userid=uid))   # renamed: recreate
            old = None
        if not old:
            must(f"createuser {uid}", form(f"{BASE}/services/testu/personas/createuser.json",
                                           email=uid, firstName=first, lastName=last, role=p["role"], team=p["team"]))
            created += 1
        else:
            if not old["enabled"]:
                must(f"setenabled {uid}", form(f"{BASE}/services/testu/personas/setenabled.json", userid=uid, enabled="true"))
            must(f"setteam {uid}", form(f"{BASE}/services/testu/personas/setteam.json", userid=uid, team=p["team"]))
            must(f"setrole {uid}", form(f"{BASE}/services/testu/personas/setrole.json", userid=uid, role=p["role"]))
        must(f"setprofiles {uid}", form(f"{BASE}/services/testu/personas/setprofiles.json", user=uid,
                                        primary=profile_ids[p["title"]], extras="[]"))
        demo_avatars.write_avatar(SERVER_ROOT, CATALOG, uid, demo_avatars.avatar_svg(uid, p["gender"], p["field"]))
    for extra in [u for u in existing if u.startswith("demo.") and u not in {email(n) for n in range(1, PEOPLE + 1)}]:
        form(f"{BASE}/services/testu/personas/deleteuser.json", userid=extra)   # leftovers of older, bigger runs
    for tid, name, parent, location, cc, _, _ in TEAMS:
        boss = MANAGES.get(tid) or next((n for n in range(1, PEOPLE + 1) if PERSON[n - 1]["team"] == tid
                                         and PERSON[n - 1]["title"] == "Gerente de unidad"), None)
        must(f"saveteam {tid} manager", form(f"{BASE}/services/testu/personas/saveteam.json", id=tid, name=name, parent=parent,
                                             manager=email(boss) if boss else "", location=location, costcenter=cc))
    for tid in OLD_TEAMS:
        form(f"{BASE}/services/testu/personas/deleteteam.json", id=tid)
    print(f"people: {len(TEAMS)} teams, {PEOPLE} users ({created} created), {len(ROLES)} job profiles, avatars written; "
          f"showcase {email(SHOWCASE)} ({' '.join(name_of(SHOWCASE))}), trainer {email(TRAINER)}")


# ---------------------------------------------------------------- rows
class Rows:
    def __init__(self, cluster):
        self.lines = []
        self.n = {}
        now = iso(datetime.datetime.now())
        self.stat = {"recorddeleted": False, "mastereditclusterid": cluster, "lastmodifiedclusterid": cluster,
                     "recordmodificationdate": now, "masterrecordmodificationdate": now}

    def put(self, entity, rid, src):
        src["id"] = rid
        src["emrecordstatus"] = self.stat
        self.lines.append(({"index": {"_index": ES_INDEX, "_type": entity, "_id": rid}}, src))
        self.n[entity] = self.n.get(entity, 0) + 1
        return rid

    def next(self, kind):
        self.n[kind + "#"] = self.n.get(kind + "#", 0) + 1
        return f"demo-{kind}-{self.n[kind + '#']}"


def build_evaluations(R, by_topic, plan_by_user, done_topic, streak_of, start, end, ddhh, ciber, training):
    """Evaluation attempts (15 questions, pass 80, 14-day retake wait as in the local plans), certifications (passes in the
    window plus a historical load, some about to expire), and the badges those and the streaks earn."""
    now = datetime.datetime.now()
    qs_of = {t: [(s["id"], q) for s in secs for q in s["questions"]] for t, secs in by_topic.items()}
    counts = {}
    certified = set()

    def attempt(uid, t, number, at, score):
        pick = random.sample(qs_of[t], min(15, len(qs_of[t])))
        right = round(len(pick) * score / 100)
        answers = {q: i < right for i, (_, q) in enumerate(pick)}
        pct = round(100 * right / len(pick))
        aid = R.put("evaluationattempt", f"demo-eval-{uid[5:7]}-{'d' if t == ddhh else 'c'}{number}", dict(
            user=uid, entitytopic=t, blueprintversion=1, strategy="random", attemptnumber=number,
            questionlist=json.dumps([{"questionid": q, "sectionid": s, "position": k + 1} for k, (s, q) in enumerate(pick)]),
            total=len(pick), answermap=json.dumps(answers), status="submitted", datecreated=iso(at - datetime.timedelta(minutes=14)),
            expiresat=iso(at + datetime.timedelta(hours=24)), submitted=iso(at), finalizedby="learner", answered=len(pick),
            correct=right, scorepercent=pct, passed=pct >= 80, subtopicresults="[]", exposed=0, reused=0,
            exposurerisk=False, passpercent=80, inputs="{}"))
        counts["attempts"] = counts.get("attempts", 0) + 1
        return aid, pct

    def certify(uid, t, at, pct, aid=None, manual=False):
        R.put("certification", f"{uid}_{t}", dict(
            user=uid, entitytopic=t, attemptid=aid, passedat=iso(at), scorepercent=pct,
            validuntil=iso(at.replace(year=at.year + 1)), manual=manual, manualby=training if manual else None,
            manualreason="Carga histórica: curso presencial anual 2025-2026" if manual else None,
            reminderssent="[]", datemodified=iso(now)))
        counts["certifications"] = counts.get("certifications", 0) + 1
        certified.add((uid, t))

    def badge(uid, bid, at):
        R.put("learnerbadge", f"{uid}_{bid}", dict(user=uid, badgeid=bid, earnedat=iso(at), evidence="{}", celebrated=True))
        counts["badges"] = counts.get("badges", 0) + 1

    historical = 0
    for uid, (prof, days, my_topics) in plan_by_user.items():
        n = int(uid[5:7])
        passed_any = False
        for t in my_topics:
            passes, answers, last_day = done_topic.get((uid, t), [0, 0, None])
            if answers < 20:
                continue
            when = datetime.datetime.combine(last_day, datetime.time(random.randint(8, 18), random.randint(0, 59)))
            if n == SHOWCASE:
                if t == ddhh:   # certified three weeks ago at the first try
                    aid, pct = attempt(uid, t, 1, datetime.datetime.combine(end - datetime.timedelta(days=21), datetime.time(13, 20)), 87)
                    certify(uid, t, datetime.datetime.combine(end - datetime.timedelta(days=21), datetime.time(13, 20)), pct, aid)
                    passed_any = True
                continue        # Ciberseguridad: evaluation available, not taken yet
            if (prof == "fast" or prof == "steady" and random.random() < 0.65) and passes >= 1:
                first_fail = prof == "steady" and random.random() < 0.3
                k = 1
                if first_fail:
                    attempt(uid, t, k, when - datetime.timedelta(days=random.randint(16, 30)), random.choice([67, 73, 60]))
                    k += 1
                aid, pct = attempt(uid, t, k, when, random.choice([80, 87, 87, 93, 93, 100]))
                certify(uid, t, when, pct, aid)
                passed_any = True
            elif prof == "late" and random.random() < 0.5:
                aid, pct = attempt(uid, t, 1, when, random.choice([80, 87]))
                certify(uid, t, when, pct, aid)
                passed_any = True
            elif prof in ("slow", "stuck", "late"):
                # failed; the latest within 14 days -> "waiting" for the retake, older -> available again
                tries = random.choice([1, 1, 2])
                for k in range(tries):
                    back = random.randint(2, 12) if k == tries - 1 and random.random() < 0.6 else random.randint(15, 40)
                    at = datetime.datetime.combine(end - datetime.timedelta(days=back + (tries - 1 - k) * 16), datetime.time(random.randint(8, 18), random.randint(0, 59)))
                    if at.date() >= start:
                        attempt(uid, t, k + 1, at, random.choice([47, 53, 60, 67, 73]))
        # historical certificates from last year's classroom course: most of them expire in the coming weeks
        if (uid, ciber) not in certified and n != SHOWCASE and prof in ("steady", "slow", "lapsed", "stuck") and historical < 14:
            certify(uid, ciber, datetime.datetime(2025, 12, 12, 10, 0) + datetime.timedelta(days=historical * 3), None, manual=True)
            historical += 1
        # badges: first activity, streaks, levels, passed
        first_day = datetime.datetime.combine(days[0], datetime.time(7, 5))
        badge(uid, "first", first_day)
        s = streak_of.get(uid, 0)
        for m in (3, 5, 7, 14, 30):
            if s >= m:
                badge(uid, f"streak{m}", datetime.datetime.combine(end - datetime.timedelta(days=s - m), datetime.time(19, 0)))
        badge(uid, "subtopic", first_day + datetime.timedelta(days=3))
        if prof in ("fast", "steady", "late") or n == SHOWCASE:
            badge(uid, "competent", datetime.datetime.combine(days[len(days) * 2 // 3], datetime.time(18, 0)))
        if prof == "fast" or n == SHOWCASE:
            badge(uid, "expert", datetime.datetime.combine(days[-max(2, len(days) // 6)], datetime.time(18, 30)))
        if passed_any:
            badge(uid, "passed", datetime.datetime.combine(days[-1], datetime.time(20, 0)))
    print("evaluations: " + ", ".join(f"{v} {k}" for k, v in counts.items()) + f" ({historical} historical certifications)")


def build(topics, tutorials, by_topic, questions, cluster):
    R = Rows(cluster)
    today = datetime.date.today()
    end = today - datetime.timedelta(days=1)
    start = end - datetime.timedelta(days=DAYS - 1)
    topic_ids = list(by_topic)
    staff_ids = [email(n) for n in STAFF]
    training = email(TRAINER)
    site_of = {t[0]: (t[5], t[6]) for t in TEAMS}
    platforms = ["android", "android", "android", "ios", "web"]
    ddhh = next((t for t in topic_ids if "derechos" in (topics[t] or "").lower()), topic_ids[-1])
    ciber = next((t for t in topic_ids if t != ddhh), ddhh)

    # ---- learning: every person, their topics, a growth curve, sessions on study days
    plan_by_user = {}
    studied = {}     # user -> set of question ids
    channels = {}    # question -> [user ids who answered it]
    done_topic = {}  # (user, topic) -> [passes completed, answers, day the last pass completed]
    streak_of = {}
    for n in range(1, PEOPLE + 1):
        uid, prof = email(n), profile_of(n)
        a0, a1, span = PROFILES[prof]
        if prof == "idle":
            continue
        my_topics = topic_ids if len(topic_ids) <= 2 else random.sample(topic_ids, 2 if n % 3 else 1)
        if prof == "late":
            s0, s1 = start + datetime.timedelta(days=int(DAYS * 0.5)), end
        elif prof == "lapsed":
            s0, s1 = start, start + datetime.timedelta(days=int(DAYS * span))
        else:
            s0, s1 = start + datetime.timedelta(days=random.randint(0, 6)), end
        n_days = max(3, int((s1 - s0).days * random.uniform(0.28, 0.5)))
        pool = [s0 + datetime.timedelta(days=i) for i in range((s1 - s0).days + 1)]
        pool = [d for d in pool for _ in (range(3) if d.weekday() < 5 else range(1))]
        days = set(random.sample(pool, min(n_days, len(set(pool)))))
        streak = 18 if n == SHOWCASE else (random.choice(STREAKS[prof]) if s1 == end else 0)
        streak_days = {end - datetime.timedelta(days=i) for i in range(streak)}
        hour_now = datetime.datetime.now().hour
        if streak and n != SHOWCASE and hour_now >= 9 and random.random() < 0.7:
            streak_days.add(today)   # most streakers already did today's challenge (the showcase still has it pending)
        days = sorted(days | streak_days)
        streak_of[uid] = streak
        studied[uid] = set()
        # passes per topic, topics interleaved: mastery reads the LATEST attempt per question, so every topic's last pass,
        # answered at the person's final accuracy, sets their band. The showcase is certified in DDHH and competent in Ciber.
        passes = {t: 3 for t in my_topics}
        if n == SHOWCASE:
            passes = {ddhh: 3, ciber: 2}
        flat = []
        for rnd in range(3):
            for t in my_topics:
                if rnd < passes.get(t, 0):
                    flat += [(t, s, q, rnd) for s in by_topic[t] for q in s["questions"]]
        n_dc = sum(1 for d in days if d in streak_days)
        per_day = max(4, -(-(len(flat) - 8 * n_dc) // max(1, len(days) - n_dc)))
        cursor = 0
        site = site_of[team_of(n)]
        answered_flat = []
        for di, day in enumerate(days):
            dc = day in streak_days or (di % 4 == 3)
            chunk = flat[cursor:cursor + (8 if dc else per_day)]
            cursor += len(chunk)
            if not chunk:
                if day not in streak_days or not answered_flat:
                    continue
                uniq = list({x[2]: x for x in answered_flat}.values())
                chunk = random.sample(uniq, min(8, len(uniq)))   # review on a streak day
            answered_flat += chunk
            progress = di / max(1, len(days) - 1)
            acc = a0 + (a1 - a0) * (1 / (1 + 2.718 ** (-9 * (progress - 0.4))))   # the last pass runs at the final accuracy
            if n == SHOWCASE:
                acc = 0.9 if chunk[0][0] == ciber and chunk[0][3] == 1 else acc   # Ciber's second pass: solid competent
            hour = random.randint(6, hour_now - 2) if day == today else random.choice([6, 7, 8, 12, 13, 14, 17, 18, 19])
            at = datetime.datetime.combine(day, datetime.time(hour, random.randint(0, 59)))
            first = at
            platform = "android" if n == SHOWCASE else random.choice(platforms)
            sid_open = R.next("s")
            lat, lon = site[0] + random.uniform(-0.03, 0.03), site[1] + random.uniform(-0.03, 0.03)
            R.put("usageevent", R.next("ev"), dict(user=uid, datecreated=iso(at - datetime.timedelta(minutes=1)), type="open",
                                                  sessionid=sid_open, platform=platform, appversion="1.4.0",
                                                  lat=round(lat, 2), lon=round(lon, 2)))
            mode = "dailychallenge" if dc else "learn"
            if dc:   # the day's set, created just before its answers: StreakCalc counts the day once every item is answered
                R.put("dailychallengeset", f"{uid}_{day.strftime('%Y%m%d')}", dict(
                    user=uid, localdate=day.isoformat(), day=iso(datetime.datetime.combine(day, datetime.time(0, 0))),
                    datecreated=iso(at - datetime.timedelta(seconds=30)), timezone="America/Lima", algorithmversion="dc-v0", inputs="{}",
                    questionlist=json.dumps([{"bucket": "review" if rnd else "new", "reason": "review" if rnd else "new", "topicid": t,
                                              "questionid": q, "sectionid": s["id"], "tutorialid": s["tutorial"], "position": k + 1,
                                              "done": True} for k, (t, s, q, rnd) in enumerate(chunk)])))
            by_sec = {}
            for t, s, q, rnd in chunk:
                by_sec.setdefault(s["id"], (t, s, []))[2].append(q)
            for sec_id, (t, s, qs) in by_sec.items():
                if mode == "learn" and progress > 0.6 and random.random() < 0.3:
                    mode_here = "improve"
                else:
                    mode_here = mode
                sess = uid + "_" + hexid(uid, day, sec_id)
                R.put("learningsession", sess, dict(user=uid, mode=mode_here, scopetype=None if mode_here == "dailychallenge" else "subtopic",
                                                    scopeid=None if mode_here == "dailychallenge" else sec_id,
                                                    questionlist=json.dumps(qs), algorithmversion=f"{mode_here}-v1", policyversion=1,
                                                    inputs="{}", datecreated=iso(at), expiresat=iso(at + datetime.timedelta(days=7))))
                for q in qs:
                    at += datetime.timedelta(seconds=random.randint(25, 160))
                    qd = questions[q]
                    ok = random.random() < acc
                    opts = opts_of(qd)
                    correct = correct_of(qd)
                    wrong = [o for o in opts if o != correct] or opts
                    hint = 0 if ok or random.random() < 0.7 else random.randint(1, 2)
                    attempt = hexid("att", uid, q, at)[:24]
                    R.put("tutoranswer", f"{uid}_{attempt}", {
                        "user": uid, "attemptid": attempt, "entityquestion": q, "entitytutorial": s["tutorial"],
                        "componentsection": sec_id, "mode": mode_here,
                        "scopetype": None if mode_here == "dailychallenge" else "subtopic",
                        "scopeid": None if mode_here == "dailychallenge" else sec_id,
                        "selectedoption": correct if ok else random.choice(wrong),
                        "answerconfidence": confidence(ok, prof, acc), "hintlevel": hint,
                        "iscorrect": "true" if ok else "false",
                        "pointsearned": ({"beginner": 10, "competent": 20, "expert": 40}.get(qd.get("mcqcognitivelevel"), 10) if ok else 0.0),
                        "bonusearned": 0.0, "channel": f"demo-ch-{n:02d}", "learningsession": sess,
                        "datecreated": iso(at), "lastpenalty": iso(at)})
                    studied[uid].add(q)
                    channels.setdefault(q, []).append((uid, at, ok, s))
            for t, s, q, rnd in chunk:
                d = done_topic.setdefault((uid, t), [0, 0, None])
                d[1] += 1
                d[0] = max(d[0], rnd)
                d[2] = day
            # foreground spans
            span_at = first
            for k in range(random.randint(1, 3)):
                length = random.randint(240, 1500)
                sid = R.next("s")
                R.put("usageevent", R.next("ev"), dict(user=uid, datecreated=iso(span_at), type="resume", sessionid=sid, platform=platform))
                R.put("usageevent", R.next("ev"), dict(user=uid, datecreated=iso(span_at + datetime.timedelta(seconds=length)), type="pause",
                                                      sessionid=sid, seconds=length, platform=platform))
                span_at += datetime.timedelta(seconds=length + random.randint(60, 600))
        plan_by_user[uid] = (prof, days, my_topics)
        # onboarding: everybody who studied finished it on their first day
        R.put("learneronboarding", uid, dict(user=uid, started=iso(datetime.datetime.combine(days[0], datetime.time(6, 50))),
                                             finished=iso(datetime.datetime.combine(days[0], datetime.time(6, 58))), opens=1,
                                             skipped=False, notify=True, goals="Aprobar la evaluación anual",
                                             whenlearn=random.choice(["shiftstart", "break", "dayend"])))

    build_evaluations(R, by_topic, plan_by_user, done_topic, streak_of, start, end, ddhh, ciber, training)

    # ---- IRIS asks: chatterbox pairs the event turns into tutorquestion rows, ratings on half
    askers = [u for u, (p, d, t) in plan_by_user.items() if d]

    def ask(i, uid, at, t=None):
        prof, days, my_topics = plan_by_user[uid]
        t = t or random.choice(my_topics)
        s = random.choice(by_topic[t])
        q = random.choice(s["questions"])
        qd = questions[q]
        ch = R.next("chq")
        qid_row = R.put("chatterbox", ch, {
            "user": uid, "channel": ch, "date": iso(at), "messagetype": "system", "functionname": "chat_tutor_usercomment",
            "chatmessagestatus": "completed",
            "agentcontextvalues": json.dumps({"skiploader": "true", "componentid": s["id"], "sectionid": s["id"], "questionid": q,
                                              "tutorialid": s["tutorial"],
                                              "query": random.choice(IRIS_QUESTIONS).format(sec=s["name"], kw=kw_of(qd))}, ensure_ascii=False)})
        reply_at = at + datetime.timedelta(seconds=random.randint(20, 90))
        reply = random.choice(IRIS_REPLIES).format(sec=s["name"], kw=kw_of(qd))
        if i % 2 == 0:
            reply += CITATION.format(tut=tutorials[s["tutorial"]][0][:40], page=random.randint(2, 30))
        R.put("chatterbox", R.next("cha"), {"user": "agent", "channel": ch, "date": iso(reply_at), "replytoid": qid_row,
                                            "message": reply, "functionname": "chat_tutor_usercomment", "chatmessagestatus": "completed"})
        if random.random() < 0.6:
            R.put("usageevent", R.next("ev"), dict(user=uid, datecreated=iso(reply_at + datetime.timedelta(seconds=random.randint(20, 300))),
                                                  type="iris_rate", channel=ch, componentsection=s["id"], entityquestion=q,
                                                  rating="helpful" if random.random() < 0.78 else "nothelpful", platform="android"))

    for i in range(int(PEOPLE * 3)):
        uid = askers[i % len(askers)]
        ask(i, uid, datetime.datetime.combine(random.choice(plan_by_user[uid][1]), datetime.time(random.randint(7, 19), random.randint(0, 59))))
    for k, back in enumerate([0, 1, 3, 6, 9]):   # the showcase's recent IRIS chats, both topics
        ask(k * 2, email(SHOWCASE), datetime.datetime.combine(end - datetime.timedelta(days=back), datetime.time(random.randint(7, 19), random.randint(0, 59))),
            ciber if k % 2 == 0 else ddhh)

    # ---- conversations: threads on the questions people answered, heavier in the last two weeks
    def notify(recipient, actor, ntype, text, channel, msgid, at, q=None, tut=None, topic=None):
        if recipient == actor or not recipient.startswith("demo."):
            return
        R.put("learnernotification", R.next("n"), dict(user=recipient, actor=actor, actorname=(" ".join(name_of(int(actor[5:7]))) if actor.startswith("demo.") else "IRIS"),
                                                       type=ntype, text=text[:120], channel=channel, messageid=msgid, entityquestion=q or "",
                                                       entitytutorial=tut or "", entitytopic=topic or "", read=at < datetime.datetime.now() - datetime.timedelta(days=3),
                                                       datecreated=iso(at)))

    popular = sorted(channels.items(), key=lambda kv: -len(kv[1]))
    thread_qs = [q for q, _ in popular[: max(12, len(popular) // 3)]]
    waiting_left = max(4, len(thread_qs) // 6)
    for i, q in enumerate(thread_qs):
        qd, answered = questions[q], channels[q]
        s = answered[0][3]
        ch = f"q-{q}"
        recent_bias = i % 3 != 0
        base_day = end - datetime.timedelta(days=random.randint(0, 12) if recent_bias else random.randint(10, DAYS - 5))
        at = datetime.datetime.combine(base_day, datetime.time(random.randint(6, 20), random.randint(0, 59)))
        people = [u for u, _, _, _ in answered]
        opener_uid = random.choice(people)
        opts = opts_of(qd)
        correct = correct_of(qd)
        wrong = [o for o in opts if o != correct] or opts
        staff_n = random.choice(list(STAFF))
        text = random.choice(LEARNER_COMMENTS).format(q=(qd.get("question") or "")[:70].rstrip("? ") , opt=random.choice(wrong), kw=kw_of(qd),
                                                      staff=" ".join(name_of(staff_n)), peer=first_of(int(random.choice(people)[5:7])))
        top = R.put("chatterbox", R.next("c"), {"user": opener_uid, "channel": ch, "date": iso(at), "message": text, "messageplain": text,
                                               "functionname": "testu_social", "moduleid": "entityquestion", "entityid": q})
        if "@" in text:
            notify(email(staff_n), opener_uid, "mention", text, ch, top, at, q, s["tutorial"], s["topic"])
        last_by_learner = True
        n_replies = random.choice([0, 0, 1, 1, 2, 3, 4])
        prev = top
        for k in range(n_replies):
            at += datetime.timedelta(hours=random.uniform(0.3, 30))
            if at > datetime.datetime.now():
                break
            who_kind = random.choices(["learner", "staff", "tutor"], [0.45, 0.4, 0.15])[0]
            if who_kind == "staff":
                who = random.choice(staff_ids)
                text = random.choice(STAFF_REPLIES).format(first=first_of(int(opener_uid[5:7])), kw=kw_of(qd))
                last_by_learner = False
            elif who_kind == "tutor":
                who = "tutor"
                text = random.choice(TUTOR_REPLIES).format(first=first_of(int(opener_uid[5:7])), kw=kw_of(qd), opt=random.choice(wrong))
                last_by_learner = False
            else:
                who = random.choice(people)
                text = random.choice(LEARNER_COMMENTS[:8] + LEARNER_COMMENTS[9:]).format(q=(qd.get("question") or "")[:70].rstrip("? "), opt=random.choice(wrong),
                                                                                           kw=kw_of(qd), staff="", peer=first_of(int(opener_uid[5:7])))
                last_by_learner = True
            mid = R.put("chatterbox", R.next("c"), {"user": who, "channel": ch, "date": iso(at), "message": text, "messageplain": text,
                                                   "functionname": "testu_social", "moduleid": "entityquestion", "entityid": q,
                                                   "replytoid": top if k % 2 == 0 else prev})
            notify(opener_uid, who, "reply", text, ch, mid, at, q, s["tutorial"], s["topic"])
            prev = mid
            for _ in range(random.randint(0, 3)):
                ru = random.choice(people)
                R.put("chatterboxreaction", R.next("r"), dict(messageid=mid, user=ru, name=random.choice(["like", "like", "applause", "support", "idea"]),
                                                             date=iso(at + datetime.timedelta(minutes=random.randint(2, 300)))))
                notify(who, ru, "reaction", text, ch, mid, at + datetime.timedelta(minutes=5), q, s["tutorial"], s["topic"])
        # keep a few RECENT threads genuinely unanswered; every older one and most recent ones get a staff close
        stale = (datetime.datetime.now() - at).days > 6
        if last_by_learner and (stale or waiting_left <= 0 or random.random() < 0.8):
            at += datetime.timedelta(hours=random.uniform(1, 20))
            if at < datetime.datetime.now():
                who = random.choice(staff_ids)
                text = random.choice(STAFF_REPLIES).format(first=first_of(int(opener_uid[5:7])), kw=kw_of(qd))
                mid = R.put("chatterbox", R.next("c"), {"user": who, "channel": ch, "date": iso(at), "message": text, "messageplain": text,
                                                       "functionname": "testu_social", "moduleid": "entityquestion", "entityid": q, "replytoid": top})
                notify(opener_uid, who, "reply", text, ch, mid, at, q, s["tutorial"], s["topic"])
            else:
                waiting_left -= 1
        elif last_by_learner:
            waiting_left -= 1
    # tutorial-level threads = the topic's Reseñas tab: colleagues' reviews, replies, reactions
    PEER_REPLIES = ["Totalmente de acuerdo, {first}.", "Lo mismo pensé. En mi guardia lo comentamos ayer.",
                    "Buen dato, gracias por compartir.", "Me pasó igual, {first}. Vale la pena terminarlo.",
                    "Yo lo recomendé a mi equipo, ya van tres que lo terminaron."]
    for tid, (tname, topic) in tutorials.items():
        if topic not in by_topic:
            continue
        pool = REVIEWS["derechos" if topic == ddhh else "ciber"] + TUTORIAL_COMMENTS
        authors = random.sample(askers, min(len(askers), 14))
        for k, uid in enumerate(authors):
            at = datetime.datetime.combine(end - datetime.timedelta(days=random.randint(0, 45)), datetime.time(random.randint(7, 20), random.randint(0, 59)))
            text = pool[k % len(pool)].format(sec=random.choice(by_topic[topic])["name"])
            top = R.put("chatterbox", R.next("c"), {"user": uid, "channel": f"t-{tid}", "date": iso(at), "message": text, "messageplain": text,
                                                   "functionname": "testu_social", "moduleid": "entitytutorial", "entityid": tid})
            for _ in range(random.randint(1, 7)):
                ru = random.choice(askers)
                R.put("chatterboxreaction", R.next("r"), dict(messageid=top, user=ru, name=random.choice(["like", "like", "applause", "support", "idea"]),
                                                             date=iso(at + datetime.timedelta(minutes=random.randint(5, 600)))))
            at2 = at
            for j in range(random.choice([0, 0, 1, 1, 2])):
                at2 += datetime.timedelta(hours=random.uniform(1, 30))
                if at2 >= datetime.datetime.now():
                    break
                if j == 0 and random.random() < 0.5:
                    who = random.choice(staff_ids + ["tutor"])
                    reply = f"Gracias, {first_of(int(uid[5:7]))}. Lo comparto con el equipo de contenidos."
                else:
                    who = random.choice([a for a in askers if a != uid])
                    reply = random.choice(PEER_REPLIES).format(first=first_of(int(uid[5:7])))
                mid = R.put("chatterbox", R.next("c"), {"user": who, "channel": f"t-{tid}", "date": iso(at2), "message": reply, "messageplain": reply,
                                                       "functionname": "testu_social", "moduleid": "entitytutorial", "entityid": tid, "replytoid": top})
                notify(uid, who, "reply", reply, f"t-{tid}", mid, at2, None, tid, topic)

    # the showcase's own threads: two recent questions he commented on, answered by teammates and the trainer (unread)
    me = email(SHOWCASE)
    mates = [u for u in askers if u != me and team_of(int(u[5:7])) in ("demosrops", "demosrseg", "demosrpla")]
    mine = [q for q, rows in channels.items() if any(u == me for u, _, _, _ in rows)]
    for k, q in enumerate(random.sample(mine, min(2, len(mine)))):
        qd = questions[q]
        s = next(row[3] for row in channels[q] if row[0] == me)
        ch = f"q-{q}"
        at = datetime.datetime.combine(end - datetime.timedelta(days=2 + k * 3), datetime.time(7, 40))
        text = ["En mi guardia esto lo aplicamos distinto, ¿cuál es el estándar vigente?",
                "La clave está en «" + kw_of(qd) + "». Lo comparto con mi equipo en la charla de cinco minutos."][k]
        top = R.put("chatterbox", R.next("c"), {"user": me, "channel": ch, "date": iso(at), "message": text, "messageplain": text,
                                               "functionname": "testu_social", "moduleid": "entityquestion", "entityid": q})
        replies = [(random.choice(mates), f"Buena pregunta, Renzo. Nosotros lo vimos en la inducción: es como dice la explicación."),
                   (training, random.choice(STAFF_REPLIES).format(first="Renzo", kw=kw_of(qd))),
                   (random.choice(mates), "Gracias por compartirlo, Renzo. Me sirvió para el reto de hoy.")][: 3 - k]
        for j, (who, reply) in enumerate(replies):
            at += datetime.timedelta(hours=random.uniform(1.5, 9))
            mid = R.put("chatterbox", R.next("c"), {"user": who, "channel": ch, "date": iso(at), "message": reply, "messageplain": reply,
                                                   "functionname": "testu_social", "moduleid": "entityquestion", "entityid": q, "replytoid": top})
            notify(me, who, "reply", reply, ch, mid, at, q, s["tutorial"], s["topic"])
        for ru in random.sample(mates, min(4, len(mates))):
            R.put("chatterboxreaction", R.next("r"), dict(messageid=top, user=ru, name=random.choice(["like", "applause", "support"]),
                                                         date=iso(at - datetime.timedelta(minutes=random.randint(10, 300)))))
            notify(me, ru, "reaction", text, ch, top, at - datetime.timedelta(minutes=30), q, s["tutorial"], s["topic"])


    # ---- reports and corrections: open ones recent, some already fixed with a change log
    flag_qs = random.sample(thread_qs, min(len(thread_qs), 14)) + random.sample([q for q, _ in popular[len(thread_qs):]], min(10, max(0, len(popular) - len(thread_qs))))
    random.shuffle(flag_qs)  # so corrected reports (with their change log) also land on questions that show in the inbox
    for i, q in enumerate(flag_qs):
        qd, answered = questions[q], channels[q]
        s = answered[0][3]
        opts = opts_of(qd)
        correct = correct_of(qd)
        wrong = [o for o in opts if o != correct] or opts
        reason = random.choices(["wrong", "unclear", "outdated", "other"], [0.45, 0.3, 0.15, 0.1])[0]
        status = "open" if i < len(flag_qs) * 0.55 else ("resolved" if random.random() < 0.75 else "dismissed")
        n_rep = 2 if (status == "open" and i % 4 == 0) else 1
        ids = []
        for r in range(n_rep):
            uid = random.choice([u for u, _, _, _ in answered])
            back = random.randint(0, 9) if status == "open" else random.randint(12, DAYS - 10)
            at = datetime.datetime.combine(end - datetime.timedelta(days=back), datetime.time(random.randint(7, 20), random.randint(0, 59)))
            note = random.choice(FLAG_NOTES[reason]).format(opt=random.choice(wrong), opt2=random.choice(opts))
            row = dict(user=uid, datecreated=iso(at), entityquestion=q, entitytutorial=s["tutorial"], reason=reason, note=note, status=status)
            if status != "open":
                chips, fixnote = FIX_CHIPS[reason]
                fixnote = fixnote.format(ok=correct)
                done = at + datetime.timedelta(days=random.randint(1, 4))
                row.update(resolvedby=training, resolvedate=iso(done), fixchips=json.dumps(chips if status == "resolved" else [], ensure_ascii=False),
                           fixnote=fixnote if status == "resolved" else "La pregunta está bien; el estándar vigente es el que cita.")
                if r == 0 and status == "resolved":
                    before = {"rationale": (qd.get("rationale") or "")[:60].rstrip() + "…"}
                    after = {"rationale": qd.get("rationale") or ""}
                    if reason == "wrong":
                        before["correctoption"] = random.choice(wrong)
                        after["correctoption"] = correct
                    R.put("auditevent", R.next("a"), dict(datecreated=iso(done - datetime.timedelta(minutes=20)), actor=training, action="question.edit",
                                                         targettype="entityquestion", targetid=q, before=json.dumps(before, ensure_ascii=False),
                                                         after=json.dumps(after, ensure_ascii=False)))
                notify(uid, training, "fixed" if status == "resolved" else "reviewed", " · ".join(chips) + ". " + fixnote if status == "resolved" else row["fixnote"],
                       f"q-{q}", "pending", done, q, s["tutorial"], s["topic"])
            elif r == 0 and random.random() < 0.4:
                rat = at + datetime.timedelta(hours=random.uniform(2, 30))
                if rat < datetime.datetime.now():
                    who = random.choice(staff_ids)
                    text = f"Gracias, {first_of(int(uid[5:7]))}. Lo estoy revisando con contenidos, te aviso en cuanto lo corrija."
                    row["replies"] = json.dumps([{"by": who, "name": " ".join(name_of(int(who[5:7]))), "date": iso(rat), "text": text}], ensure_ascii=False)
                    notify(uid, who, "flagreply", text, f"q-{q}", "pending", rat, q, s["tutorial"], s["topic"])
            fid = R.put("questionflag", R.next("f"), row)
            ids.append(fid)
        if status != "open":
            R.put("auditevent", R.next("a"), dict(datecreated=row["resolvedate"], actor=training, action="question." + ("fixed" if status == "resolved" else "dismissed"),
                                                 targettype="entityquestion", targetid=q, before="",
                                                 after=json.dumps({"verdict": "fixed" if status == "resolved" else "dismissed",
                                                                   "chips": json.loads(row["fixchips"]), "note": row["fixnote"], "flags": ids}, ensure_ascii=False)))
    print("rows: " + ", ".join(f"{v} {k}" for k, v in sorted(R.n.items()) if not k.endswith("#")))
    print(f"span: {start.isoformat()}..{end.isoformat()}")
    return R.lines


def twin(lines, target):
    """Moves every showcase row to `target` (a real account): user fields retargeted, ids that carry the showcase's
    email re-keyed under demo-twin- (so --wipe finds them), references to those ids rewritten. The target joins the
    showcase's team and job profile; its onboarding row and avatar are left alone."""
    me = email(SHOWCASE)
    renamed = {}
    out = []
    for a, src in lines:
        rid = a.get("index", {}).get("_id", "")
        if src is None or (src.get("user") != me and me not in rid):
            out.append((a, src))
            continue
        if a["index"]["_type"] == "learneronboarding":
            continue
        new = rid if rid.startswith("demo-") else "demo-twin-" + rid.replace(me, target)
        renamed[rid] = new
        src = dict(src, user=target if src.get("user") == me else src.get("user"), id=new)
        out.append(({"index": dict(a["index"], _id=new)}, src))
    first = next((u.get("firstName") for u in read_users() if u["id"] == target), None) or target.split("@")[0].title()
    for a, src in out:
        if src and src.get("learningsession") in renamed:
            src["learningsession"] = renamed[src["learningsession"]]
        for f in ("message", "messageplain", "text"):   # teammates address the showcase by name
            if src and isinstance(src.get(f), str):
                src[f] = src[f].replace(name_of(SHOWCASE)[0], first)
    profiles = {p["name"]: p["id"] for p in read_profiles()["profiles"]}
    must("setteam twin", form(f"{BASE}/services/testu/personas/setteam.json", userid=target, team=team_of(SHOWCASE)))
    must("setprofiles twin", form(f"{BASE}/services/testu/personas/setprofiles.json", user=target,
                                  primary=profiles[PERSON[SHOWCASE - 1]["title"]], extras="[]"))
    print(f"twin: {len(renamed)} showcase rows moved to {target} ({team_of(SHOWCASE)})")
    return out


# ---------------------------------------------------------------- recompute + report
def recompute_and_report(seeding=True):
    must("recompute", call(f"{BASE}/services/testu/analytics/recompute.json", b""))
    deadline, o = time.time() + 600, {}
    while time.time() < deadline:
        time.sleep(8)
        status, raw = call(f"{BASE}/services/testu/analytics/overview.json")
        o = json.loads(raw) if status // 100 == 2 else {}
        if not o.get("ok"):
            continue
        if seeding and o["cohort"]["activated"] >= PEOPLE * 0.8:
            break
        if not seeding and o["cohort"]["total"] < PEOPLE:
            break
    if not o.get("ok"):
        print("overview.json not ready yet; check again in a minute")
        return
    c = o["cohort"]
    print(f"cohort: total={c['total']} activated={c['activated']} active30d={c['active30d']} active7d={c['active7d']}")
    print(f"levels: {o['levels']}")
    status, raw = call(f"{BASE}/services/testu/analytics/forecast.json")
    if status // 100 == 2:
        f = json.loads(raw)
        print(f"forecast: overall {f.get('overall', {}).get('status')} current={f.get('overall', {}).get('current')} "
              + ", ".join(f"{t.get('name')}: {t.get('status')}" for t in f.get("topics", [])))


if WIPE:
    wipe()
else:
    login()
    drop_demo_rows()   # a re-seed first drops the previous run's rows: their ids follow the random stream
    ensure_people()
    content = read_content()
    lines = build(*content, cluster_name())
    if TWIN:
        lines = twin(lines, TWIN)
    es_bulk(lines)
    if NO_RECOMPUTE:
        print("rows indexed; skipping recompute (--no-recompute)")
    else:
        recompute_and_report()
