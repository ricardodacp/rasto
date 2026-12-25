"""Draws the airliners bundled in app/src/main/assets/liveries from FlightGear's traffic models.

Usage: python3 -I tools/build_liveries.py FGDATA_FOLDER [OUTPUT_FOLDER]

FGDATA_FOLDER is a checkout of https://gitlab.com/flightgear/fgdata with AI/Aircraft (GPL).
Needs Python with NumPy and Pillow. docs/aircraft-images.md explains the result.

It writes side/ and top/, with one WebP per model and livery, and index.tsv, whose lines are a
model, a livery and the ICAO codes of the airlines that wear it. "neutral" has no airline.
Pictures that already exist are kept: delete them to draw them again.

Each model is rasterised once per view into a buffer of texture coordinates and light. Every
livery of that model is then a lookup in its texture, so a new airline costs almost nothing.
"""
import os
import sys
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

os.environ.setdefault("OPENBLAS_NUM_THREADS", "1")  # The processes already share the work.

import numpy as np
from PIL import Image

SIDE, TOP = 1000, 192  # Pixels: width of a side view, and side of a square map texture.
SUPER = 3  # Samples per pixel in each direction.
ROLL = 35  # Degrees. The map leans each aircraft so that its tail, and not only its back, shows.

# ICAO type: folder, then pairs of model and texture. An airline takes the first pair that has it:
# the freighter comes first where the type has few passenger aircraft left.
MODELS = {
    "BCS3": ("220", "223.ac 223-tex.png"),
    "B712": ("717", "717.ac 717-2-map.png"),
    "B733": ("733", "73C.ac B73C-tex.png", "733.ac B733-tex.png", "73F.ac B73F-tex.png"),
    "B734": ("734", "73P.ac 73P-tex.png"),
    "B735": ("735", "735.ac 735-tex.png"),
    "B736": ("736", "736.ac 736-tex.png"),
    "B738": ("738", "737-800.ac 738-tex.png"),
    "B739": ("739", "73J.ac 73J-tex.png"),
    "B744": ("747", "74Y.ac 74Y-tex.png", "74F.ac 74F-tex.png", "744.ac 744-tex.png"),
    "B748": ("747", "74N.ac 74N-tex.png"),
    "B752": ("757", "757-200.ac 757-200-tex.png"),
    "B753": ("757", "757-300.ac 757-300-tex.png"),
    "B763": ("767", "763.ac 763-tex.png", "76Y.ac 76Y-tex.png"),
    "B772": ("777", "77L.ac 77L-tex.png"),
    "B77L": ("777", "77F.ac 77F-tex.png"),
    "B77W": ("777", "77W.ac 77W-tex.png"),
    "B788": ("787", "788.ac 788-tex.png"),
    "B789": ("787", "789.ac 789-tex.png"),
    "A306": ("A300", "ABY.ac ABY-tex.png", "AB6.ac AB6-tex.png", "A300.ac a300-tex.png"),
    "A310": ("A310", "A310.ac a310.png"),
    "A319": ("A319", "A319.ac A319-tex.png"),
    "A320": ("A320", "A320.ac A320-tex.png"),
    "A321": ("A321", "A321.ac A321-tex.png"),
    "A332": ("A332", "A332.ac A332-tex.png", "A33X.ac A33X-tex.png"),
    "A333": ("A333", "A333.ac A333-tex.png"),
    "A343": ("A343", "A343.ac A343-tex.png"),
    "A345": ("A345", "A345.ac A345-tex.png"),
    "A346": ("A346", "A346.ac A346-tex.png"),
    "A359": ("A350", "359.ac 359-tex.png"),
    "A388": ("A380", "388.ac 388-tex.png"),
    "AT45": ("AT4", "AT4.ac AT4-tex.png"),
    "AT76": ("AT7", "AT7.ac AT7-tex.png"),
    "B463": ("BAE146-300", "BAE146-300.ac BEA146-300-tex.png"),
    "CRJ2": ("CR2", "CR2.ac CR2-tex.png"),
    "CRJ7": ("CR7", "CR7.ac CR7-tex.png"),
    "CRJ9": ("CR9", "CR9.ac CR9-tex.png"),
    "DH8C": ("DH3", "DH3.ac DH3-tex.png"),
    "DH8D": ("DH4", "DH4.ac DH4-tex.png"),
    "E170": ("E70", "ERJ170.ac ERJ170-tex.png"),
    "E75L": ("E70", "ERJ175.ac ERJ175-tex.png"),
    "E190": ("E90", "E90.ac E90-tex.png"),
    "E195": ("E95", "E95.ac E95-tex.png"),
    "E145": ("ERJ145", "ERJ-145.ac 145-map.png"),
    "F100": ("Fokker-100", "100.ac 100-tex.png"),
    "F70": ("Fokker-70", "F70.ac F70-tex.png"),
    "MD11": ("M11", "M1F.ac M1F-tex.png"),
    "SF34": ("SF3", "SF3.ac SF3-tex.png"),
    "SB20": ("Saab-2000", "Saab-2000.ac saab-2000-tex.png"),
}

# Liveries of another company with the same name, painted for one occasion or left unfinished.
MISLEADING = {("A320", "Cyprus"), ("A333", "EvaAir"), ("A343", "AirTahiti"), ("B744", "Malaysia"), ("SB20", "Loganair")}

# Models whose neutral livery is the manufacturer's own.
HOUSE_COLOURS = {"A306", "B748", "BCS3", "CRJ9", "E195"}

# FlightGear's folder for each livery, and the airlines that fly in it, by ICAO code. A subsidiary
# shares the livery of its group unless a line above gives it its own. Airlines that closed or
# changed their brand are left out, and so are regional ones that fly for several brands.
AIRLINES = dict(
    line.split("=")
    for line in """
Default=
AirCanadaExpress=JZA
AirCanadaRouge=ROU
AirEuropaExpress=OVA
AirCaledonie=TPC
AmericanEagle=ENY JIA PDT
ANAWings=AKX ANA
ANA=ANA AKX
AzoresAirlines=RZO
CargoluxItalia=ICV
DeltaConnection=EDV
Hop=HOP
Hop!=HOP
IberiaExpress=IBS
IberiaRegional=ANE
LufthansaCargo=GEC
LufthansaCityline=CLH DLH
NoRRA=FCM FIN
QantasLink=QLK QJE NWK EAQ SSQ
TunisAirExpress=TUX
AeroMexico=AMX
AeroMexicoConnect=SLI
AeroUnion=TNO
Aegean=AEE
AerLingus=EIN EAI
Aeroflot=AFL
Aeromexico=AMX SLI
AirAlgerie=DAH
AirAsia=AXM AWQ AIQ APG
AirAsiaX=XAX
AirAstana=KZR
AirBaltic=BTI
AirCalin=ACI
AirCanada=ACA
AirCaraibes=FWI
AirChina=CCA CNM
AirCorsica=CCM
AirDolomiti=DLA
AirEuropa=AEA
AirFrance=AFR
AirIndia=AIC
AirMadagascar=MDG
AirMauritius=MAU
AirNewZealand=ANZ
AirNiugini=ANG
AirSerbia=ASL
AirTahiti=VTA
AirTahitiNui=THT
AirTransat=TSC
AirVanuatu=AVN
AlaskaAirlines=ASA QXE
American=AAL ENY JIA PDT
AmericanAirlines=AAL
Amerijet=AJT
Arik=ARA
ArkiaIsraeliAirlines=AIZ
Asiana=AAR
ASL=TAY ABR FPO
ATI=ATN
Austrian=AUA
AustrianAirlines=AUA
AviaTraffic=AVJ
Avianca=AVA TAI LRC
Azerbaijan=AHY
Belavia=BRU
BinterCanarias=IBB
BritishAirways=BAW SHT CFE EFW
Brussels=BEL
BulgariaAir=LZB
CanaryFly=CNF
Cargolux=CLX
Cathay=CPA
CathayPacific=CPA
Cebu=CEB SRQ
ChinaAirlines=CAL
ChinaEastern=CES
ChinaExpress=HXA
ChinaSouthern=CSN
CopaAirlines=CMP
Corendon=CAI CXI CND
Corsair=CRL
Croatia=CTN
Cyprus=CYP
Delta=DAL EDV
DHL=BCS DHK DHX DAE
EasternAirways=EZE
EasyJet=EZY EJU EZS
Edelweiss=EDW
EgyptAir=MSR
Egyptair=MSX MSR
ELAL=ELY
Emirates=UAE
Ethiopian=ETH
Etihad=ETD
EtihadAirways=ETD
EuroAtlantic=MMZ
Eurowings=EWG EWE
EvaAir=EVA
FedEx=FDX
FijiAirways=FJI
Finnair=FIN
FlyDubai=FDB
Frenchbee=FBU
Garuda=GIA
GarudaIndonesia=GIA
GOL=GLO
GulfAir=GFA
Hainan=CHH
Hawaiian=HAL
Helvetic=OAW
Iberia=IBE
IbexAirlines=IBX
IcelandAir=ICE
Icelandair=ICE
IranAir=IRA
IraqiAirways=IAW
IsrairAirlines=ISR
JAL=JAL
Jambojet=JMA
Jet2=EXS
JetBlue=JBU
JetStar=JST
Jetstar=JST JJP
KenyaAirways=KQA
KLM=KLM KLC
Korean=KAL
KoreanAir=KAL
Kuwait=KAC
KuwaitAirways=KAC
LATAM=LAN TAM LPE LNE ARE LAP LTG LCO
LionAir=LNI TLM
LoganAir=LOG
Loganair=LOG
LOT=LOT
Lufthansa=DLH CLH LHX
Luxair=LGL
Malaysia=MAS
MalaysiaAirlines=MAS
MandarinAirlines=MDA
Martinair=MPH
MasAir=MAA
MEA=MEA
MNG-cargo=MNB
NordStar=TYA
NorthernAirCargo=NAC
Norwegian=NOZ NSZ NAX
NouvelAir=LBT
OmanAir=OMA
Peach=APJ
Pegasus=PGT
Peoples=PEV
Philippines=PAL GAP
PIA=PIA
Pobeda=PBD
PolarAirCargo=PAC
Qantas=QFA EFA NWK
Qatar=QTR
QatarAirways=QTR
RegionalExpress=RXA
Rossiya=SDM
RoyalAirMaroc=RAM RXP
RoyalBrunei=RBA
RoyalJordanian=RJA
RusLine=RLU
Rwandair=RWD
Ryanair=RYR RUK MAY RYS
SAS=SAS SZS
SATA=SAT RZO
Saudia=SVA
Scandinavian=SAS SZS
ScandinavianAirlines=SAS SZS
Scoot=TGW
Siberian=SBI
Singapore=SIA
SingaporeAirlines=SIA
SkyLeaseCargo=KYE
SkyUp=SQP SEU
SmartWings=TVS TVP TVQ TVL
SolaseedAir=SNJ
SouthAfrican=SAA
SouthAfricanAirways=SAA
Srilankan=ALK
SunExpress=SXS
Swiss=SWR
SyrianAir=SYR
TAP=TAP PGA
Tarom=ROT
TasmanCargo=TMN
Thai=THA
TMA-cargo=TMA
Transavia=TRA TVF
TunisAir=TAR
Tunisair=TAR
Turkish=THY
TurkishAirlines=THY
Turkmenistan=TUA
UNIAir=UIA
United=UAL GJS UCA
UnitedAirlines=UAL
UPS=UPS
UralAirlines=SVR
UTair=UTA
UzbekistanAirways=UZB
VietnamAirlines=HVN
VirginAtlantic=VIR
VirginAustralia=VOZ
Volotea=VOE
Vueling=VLG
WesternGlobal=WGN
WestJet=WJA WEN
Westjet=WJA WEN
Wideroe=WIF
Wizz=WZZ WMT WUK WAZ
WizzAir=WZZ WMT WUK WAZ
Yemenia=IYE
YukonAirNorth=ANT
airHongkong=AHK
""".split("\n")
    if line
)


def read_ac(path):
    """Triangles of an AC3D file: positions, normals and texture coordinates, by object."""
    lines = path.read_text("latin-1").splitlines()
    at, out = 1, []

    def parse(move, name):
        nonlocal at
        verts, crease, loc, rot, faces, rep, off = np.zeros((0, 3)), 45.0, np.zeros(3), np.eye(3), [], (1, 1), (0, 0)
        here = move
        while at < len(lines):
            word, _, rest = lines[at].strip().partition(" ")
            at += 1
            if word == "name":
                name = rest.strip('"') or name
            elif word == "data":
                size, seen = int(rest), 0
                while seen < size:
                    seen += len(lines[at]) + 1
                    at += 1
            elif word == "loc":
                loc = np.array(rest.split(), float)
            elif word == "rot":
                rot = np.array(rest.split(), float).reshape(3, 3)
            elif word == "texrep":
                rep = tuple(map(float, rest.split()))
            elif word == "texoff":
                off = tuple(map(float, rest.split()))
            elif word == "crease":
                crease = float(rest)
            elif word == "numvert":
                n = int(rest)
                verts = np.array([l.split()[:3] for l in lines[at : at + n]], float).reshape(-1, 3)
                at += n
            elif word == "SURF":
                flags, refs = int(rest, 16), []
                while not lines[at].startswith("refs"):
                    at += 1
                n = int(lines[at].split()[1])
                refs = [l.split() for l in lines[at + 1 : at + 1 + n]]
                at += 1 + n
                if flags & 15 == 0 and n >= 3:
                    faces.append((flags, [int(r[0]) for r in refs], [(float(r[1]) * rep[0] + off[0], float(r[2]) * rep[1] + off[1]) for r in refs]))
            elif word == "kids":
                here = (move[0] @ rot.T, move[0] @ loc + move[1])
                if faces:
                    out.append((name, *triangles(verts @ here[0].T + here[1], faces, crease)))
                for _ in range(int(rest)):  # Some files announce more objects than they have.
                    while at < len(lines) and not lines[at].startswith("OBJECT"):
                        at += 1
                    at += 1
                    parse(here, name)
                return

    while not lines[at].startswith("OBJECT"):
        at += 1
    at += 1
    parse((np.eye(3), np.zeros(3)), "")
    return out


def triangles(verts, faces, crease):
    corners, uvs, flat, smooth = [], [], [], []
    for flags, refs, uv in faces:
        for i in range(1, len(refs) - 1):
            corners.append((refs[0], refs[i], refs[i + 1]))
            uvs.append((uv[0], uv[i], uv[i + 1]))
            smooth.append(bool(flags & 16))
    corners, uvs, smooth = np.array(corners), np.array(uvs), np.array(smooth)
    p = verts[corners]
    flat = np.cross(p[:, 1] - p[:, 0], p[:, 2] - p[:, 0])  # Its length weighs each face by area.
    unit = flat / np.maximum(np.linalg.norm(flat, axis=1, keepdims=True), 1e-12)
    around = [[] for _ in verts]
    for t, c in enumerate(corners):
        for v in c:
            around[v].append(t)
    normals, limit = np.repeat(unit[:, None], 3, 1), np.cos(np.radians(crease))
    for t in np.flatnonzero(smooth):
        for k in range(3):
            near = np.array(around[corners[t, k]])
            near = near[unit[near] @ unit[t] >= limit]
            if len(near):
                total = flat[near].sum(0)
                normals[t, k] = total / max(np.linalg.norm(total), 1e-12)
    return p, normals, uvs


def rasterise(points, width, height):
    """The nearest triangle in each pixel, with its barycentric weights. x right, y down, z near."""
    depth = np.full((height, width), -np.inf)
    face = np.full((height, width), -1, np.int32)
    weight = np.zeros((height, width, 3), np.float32)
    low = np.floor(points[..., :2].min(1)).astype(int)
    high = np.ceil(points[..., :2].max(1)).astype(int) + 1
    for t, (a, b, c) in enumerate(points):
        x0, y0 = max(low[t, 0], 0), max(low[t, 1], 0)
        x1, y1 = min(high[t, 0], width), min(high[t, 1], height)
        area = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
        if x0 >= x1 or y0 >= y1 or abs(area) < 1e-9:
            continue
        x, y = np.arange(x0, x1) + 0.5, (np.arange(y0, y1) + 0.5)[:, None]
        v = ((x - a[0]) * (c[1] - a[1]) - (y - a[1]) * (c[0] - a[0])) / area
        w = ((b[0] - a[0]) * (y - a[1]) - (b[1] - a[1]) * (x - a[0])) / area
        u = 1 - v - w
        z = u * a[2] + v * b[2] + w * c[2]
        box = np.s_[y0:y1, x0:x1]
        hit = (u >= -1e-6) & (v >= -1e-6) & (w >= -1e-6) & (z > depth[box])
        depth[box][hit], face[box][hit] = z[hit], t
        weight[box][hit] = np.stack([u, v, w], -1)[hit]
    return depth, face, weight


def unit(*v):
    v = np.array(v, float)
    return v / np.linalg.norm(v)


def basis(view):
    """Rows are right, down and towards the viewer, for a camera looking along -view."""
    right = np.cross((0, 1, 0), view)
    right /= np.linalg.norm(right)
    return np.stack([right, -np.cross(view, right), view])


class View:
    """A model seen from one direction, ready to receive any livery."""

    def __init__(self, parts, axes, sun, width, height, fill):
        p, n, uv = (np.concatenate([part[i] for part in parts]) for i in (1, 2, 3))
        w, h = width * SUPER, height * SUPER
        seen = p @ axes.T
        low, high = seen.min((0, 1)), seen.max((0, 1))
        scale = fill * min(w / (high[0] - low[0]), h / (high[1] - low[1]))
        shift = np.array([w / 2, h / 2, 0]) - (low + high) / 2 * scale * np.array([1, 1, 0])
        depth, face, weight = rasterise(seen * scale + shift, w, h)
        self.shape, self.mask = (h, w), face >= 0
        f, k = face[self.mask], weight[self.mask][..., None]
        where, normal, self.uv = ((a[f] * k).sum(1) for a in (p, n, uv))
        normal /= np.maximum(np.linalg.norm(normal, axis=1, keepdims=True), 1e-9)
        eye = axes[2]
        normal *= np.where(normal @ eye < 0, -1, 1)[:, None]  # Open surfaces show their back.

        # Shadows: the same rasteriser, from the sun.
        lit = basis(sun)
        s = p @ lit.T
        low, high = s.min((0, 1)), s.max((0, 1))
        size = 1400
        zoom = (size - 8) / max(high[0] - low[0], high[1] - low[1])
        far, _, _ = rasterise((s - low) * zoom + 4, size, size)
        q = (where @ lit.T - low) * zoom + 4
        bias = 0.012 * (high[0] - low[0]) * zoom / 10 + 4
        shade = np.zeros(len(q))
        for dx in (-2, 0, 2):
            for dy in (-2, 0, 2):
                x = np.clip(q[:, 0] + dx, 0, size - 1).astype(int)
                y = np.clip(q[:, 1] + dy, 0, size - 1).astype(int)
                shade += far[y, x] < q[:, 2] + bias
        shade /= 9
        shade = 0.25 + 0.75 * shade  # Sunlight scattered into the shadows.

        up = normal[:, 1]
        sky = np.array([0.93, 0.98, 1.06]) * (0.5 + 0.5 * up)[:, None] + np.array([0.62, 0.60, 0.58]) * (0.5 - 0.5 * up)[:, None]
        direct = np.clip(normal @ sun, 0, None) * shade
        half = sun + eye
        half /= np.linalg.norm(half)
        self.light = (0.60 * sky + 0.46 * direct[:, None] * np.array([1.05, 1.0, 0.94])).astype(np.float32)
        self.gloss = (0.20 * np.clip(normal @ half, 0, 1) ** 60 * shade)[:, None].astype(np.float32)
        self.rim = (0.10 * (1 - np.clip(normal @ eye, 0, 1)) ** 3 * (0.5 + 0.5 * up))[:, None].astype(np.float32)
        self.uv = self.uv.astype(np.float32)

    def paint(self, texture):
        th, tw = texture.shape[:2]
        x = (self.uv[:, 0] % 1.0) * tw - 0.5
        y = ((1 - self.uv[:, 1]) % 1.0) * th - 0.5
        x0, y0 = np.floor(x).astype(int), np.floor(y).astype(int)
        fx, fy = (x - x0)[:, None], (y - y0)[:, None]
        t = lambda dx, dy: texture[(y0 + dy) % th, (x0 + dx) % tw]
        rgba = (t(0, 0) * (1 - fx) + t(1, 0) * fx) * (1 - fy) + (t(0, 1) * (1 - fx) + t(1, 1) * fx) * fy
        colour = np.clip(rgba[:, :3] * self.light + self.gloss + self.rim, 0, 1)
        h, w = self.shape
        image = np.zeros((h, w, 4), np.float32)
        image[self.mask] = np.concatenate([colour * rgba[:, 3:], rgba[:, 3:]], 1)
        image = image.reshape(h // SUPER, SUPER, w // SUPER, SUPER, 4).mean((1, 3))
        image[..., :3] = np.clip(image[..., :3] / np.maximum(image[..., 3:], 1e-6), 0, 1) ** (1 / 2.2)
        return Image.fromarray((image * 255 + 0.5).astype(np.uint8), "RGBA")


def load_texture(path):
    """Linear RGBA, so that light and averages behave like light."""
    rgba = np.asarray(Image.open(path).convert("RGBA"))
    level = np.arange(256, dtype=np.float32) / 255
    return np.concatenate([(level**2.2)[rgba[..., :3]], level[rgba[..., 3:]]], -1)


def unpaint(paths):
    """A white aircraft: the lightest that each point is in any livery, and white where it is not
    grey. Doors and windows are in all of them, so they stay."""
    textures = [load_texture(p) for p in paths]
    size = min(t.shape for t in textures)  # One or two are drawn larger.
    lightest = np.max([t for t in textures if t.shape == size], 0)
    rgb = lightest[..., :3]
    tint = rgb.max(-1) - rgb.min(-1)
    rgb[tint > 0.06] = 0.86
    return lightest


# Nose to the left, seen from the port side, a touch from above.
SIDE_AXES = basis(unit(0, 0.05, 1))
# Seen from above and leaning to starboard, nose up.
LEAN = np.radians(ROLL)
TOP_AXES = np.array([[0, np.sin(LEAN), -np.cos(LEAN)], [1, 0, 0], [0, np.cos(LEAN), np.sin(LEAN)]])


def views(model):
    """The aircraft in flight: wheels up, and still propellers instead of blurred discs."""
    away = lambda name: ("gear" in name and "closed" not in name and "cover" not in name) or any(w in name for w in ("blur", "wheel", "uc-"))
    parts = [o for o in read_ac(model) if not away(o[0].lower())]
    side = View(parts, SIDE_AXES, unit(-0.35, 0.8, 0.75), SIDE, round(SIDE / 3.2), 0.98)
    top = View(parts, TOP_AXES, unit(-0.45, 0.85, 0.35), TOP, TOP, 0.96)
    return side, top


def plan(root):
    """What to draw for each model: its files, and the liveries that no earlier file covers."""
    jobs = []
    for model, (folder, *pairs) in MODELS.items():
        taken = set()
        for pair in pairs:
            shape, texture = pair.split()
            wanted = []
            for livery, codes in AIRLINES.items():
                path = root / "AI/Aircraft" / folder / "Textures" / livery / texture
                new = [c for c in codes.split() or [""] if c not in taken]
                if new and path.exists() and (model, livery) not in MISLEADING:
                    taken.update(new)
                    wanted.append(("neutral" if livery == "Default" else livery.replace("!", ""), new, path))
            if wanted:
                jobs.append((model, root / "AI/Aircraft" / folder / "Models" / shape, wanted))
    return jobs


def draw(job):
    model, shape, wanted, out = job
    wanted = [w for w in wanted if not all((out / v / f"{model}-{w[0]}.webp").exists() for v in ("side", "top"))]
    side, top = views(shape) if wanted else (None, None)
    for livery, _, path in wanted:
        if livery == "neutral" and model in HOUSE_COLOURS:
            texture = unpaint(sorted(path.parent.parent.glob(f"*/{path.name}")))
        else:
            texture = load_texture(path)
        side.paint(texture).save(out / "side" / f"{model}-{livery}.webp", quality=78, method=6)
        top.paint(texture).save(out / "top" / f"{model}-{livery}.webp", quality=80, method=6)
    return model, len(wanted)


if __name__ == "__main__":
    root = Path(sys.argv[1])
    out = Path(sys.argv[2]) if len(sys.argv) > 2 else Path(__file__).resolve().parent.parent / "app/src/main/assets/liveries"
    for view in ("side", "top"):
        (out / view).mkdir(parents=True, exist_ok=True)
    jobs = plan(root)
    known = {livery for livery in AIRLINES}
    found = {p.name for p in (root / "AI/Aircraft").glob("*/Textures/*") if p.is_dir()}
    print("Skipped:", " ".join(sorted(found - known)))
    print("Without files:", " ".join(sorted(known - found)))
    current = {f"{model}-{livery}.webp" for model, _, wanted in jobs for livery, _, _ in wanted}
    for old in [f for f in out.glob("*/*.webp") if f.name not in current]:
        old.unlink()
    with ProcessPoolExecutor(min(6, os.cpu_count() or 1)) as pool:
        for model, count in pool.map(draw, [(*job, out) for job in sorted(jobs, key=lambda j: -len(j[2]))]):
            print(model, count, flush=True)
    index = [f"{model}\t{livery}\t{' '.join(codes)}" for model, _, wanted in jobs for livery, codes, _ in wanted]
    (out / "index.tsv").write_text("\n".join(index) + "\n", "utf-8")
