"""Genera el catálogo de cartas (SQLite) que va empaquetado dentro de la app.

Uso:
    py -3.13 tools/build_catalog.py            # descarga (si hace falta) y genera
    py -3.13 tools/build_catalog.py --refresh  # fuerza a descargar de nuevo

Salida: app/src/main/assets/catalog.sqlite

Fuentes (ficheros masivos de Scryfall, JSONL comprimido):
  - "default_cards": cada impresión en papel una vez (en inglés si existe; si no,
    en su idioma, p. ej. Fourth Edition Foreign Black Border).
  - "all_cards": solo para los nombres impresos en otros idiomas (--languages),
    que se guardan como alias del nombre inglés: "Ritual siniestro" -> "Dark Ritual".
"""

import argparse
import glob
import gzip
import json
import os
import re
import sqlite3
import ssl
import sys
import time
import unicodedata
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATA_DIR = os.path.join(ROOT, "data")
OUT_PATH = os.path.join(ROOT, "app", "src", "main", "assets", "catalog.sqlite")

USER_AGENT = "MTGScanner/0.1 (proyecto personal)"
BULK_INDEX = "https://api.scryfall.com/bulk-data"

# Versión del esquema: la app la compara para saber si debe recopiar el asset.
SCHEMA_VERSION = 14

# Layouts que no son cartas "de colección" normales.
SKIP_LAYOUTS = {"art_series", "token", "double_faced_token", "emblem", "vanguard", "scheme", "planar"}

FINISH_BITS = {"nonfoil": 1, "foil": 2, "etched": 4}


def ssl_context():
    # Python 3.13 activa VERIFY_X509_STRICT, que rechaza los certificados que
    # inyectan algunos antivirus. Se mantiene la verificación normal.
    ctx = ssl.create_default_context()
    ctx.verify_flags &= ~ssl.VERIFY_X509_STRICT
    return ctx


def http_get(url, accept="*/*"):
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": accept})
    return urllib.request.urlopen(req, context=ssl_context(), timeout=60)


def download_bulk(kind, refresh):
    os.makedirs(DATA_DIR, exist_ok=True)
    index = json.load(http_get(BULK_INDEX, "application/json"))
    entry = next(b for b in index["data"] if b["type"] == kind)
    url = entry["jsonl_download_uri"]
    path = os.path.join(DATA_DIR, url.rsplit("/", 1)[1])
    if os.path.exists(path) and not refresh:
        print(f"Usando {path} (ya descargado)")
        return path, entry["updated_at"]
    print(f"Descargando {url} ...")
    tmp = path + ".part"
    with http_get(url) as resp, open(tmp, "wb") as f:
        while chunk := resp.read(1 << 20):
            f.write(chunk)
    os.replace(tmp, path)
    return path, entry["updated_at"]


def norm_name(s):
    """Normaliza un nombre para compararlo con el texto del OCR."""
    s = unicodedata.normalize("NFKD", s)
    s = "".join(c for c in s if not unicodedata.combining(c))
    return re.sub(r"[^a-z0-9]", "", s.lower())


def norm_number(s):
    """'0123' -> '123'; las cartas nuevas imprimen ceros a la izquierda."""
    s = s.lower()
    stripped = s.lstrip("0")
    return stripped if stripped else s


SPECIAL_EFFECTS = {"showcase", "extendedart", "inverted", "etched", "fullart", "textless"}


def symbol_style(c):
    """Cómo va impreso el símbolo: el marco ("2015"...) y "x" si es una variante
    (sin borde, showcase, arte extendido...), que lo dibujan distinto."""
    effects = set(c.get("frame_effects") or [])
    special = c.get("full_art") or c.get("border_color") == "borderless" or effects & SPECIAL_EFFECTS
    return (c.get("frame") or "") + ("x" if special else "")


# Formatos cuya legalidad se guarda, en este orden (2 bits cada uno). Igual en la app (Legality.kt).
FORMATS = ["standard", "pioneer", "modern", "legacy", "vintage", "commander", "pauper"]
LEGAL_CODES = {"legal": 1, "restricted": 2, "banned": 3}


def legality_bits(c):
    """Legalidad de la carta en FORMATS: 0 no legal, 1 legal, 2 restringida, 3 prohibida."""
    legal = c.get("legalities") or {}
    return sum(LEGAL_CODES.get(legal.get(f), 0) << (2 * i) for i, f in enumerate(FORMATS))


def card_colors(c):
    """Colores de la carta ("WUBRG" en orden); en las de dos caras, los de ambas."""
    found = set(c.get("colors") or [])
    for face in c.get("card_faces", []):
        found.update(face.get("colors") or [])
    return "".join(x for x in "WUBRG" if x in found)


def price(prices, key):
    v = prices.get(key)
    return float(v) if v else None


def fetch_sets():
    """Tipo y tamaño impreso de cada edición (no vienen en el fichero de cartas)."""
    data = json.load(http_get("https://api.scryfall.com/sets", "application/json"))["data"]
    return {x["code"]: (x.get("set_type"), x.get("printed_size") or x.get("card_count")) for x in data}


def jsonl(path):
    with gzip.open(path, "rt", encoding="utf-8") as f:
        for line in f:
            line = line.strip().rstrip(",")
            if line and line not in "[]":
                yield line


def foreign_names(all_cards_path, languages):
    """Alias (nombre impreso normalizado, nombre inglés, idioma) en los idiomas pedidos,
    y en qué idiomas se imprimió cada edición ({set: {idiomas}}).

    También guarda en data/ una lista de impresiones con escaneo en alta
    resolución por idioma, para generar fotos de prueba (tools/make_testset.py).
    """
    counts = {}
    samples = []
    set_langs = {}
    markers = tuple(f'"lang":"{lang}"' for lang in languages)
    for line in jsonl(all_cards_path):
        if not any(m in line for m in markers):  # filtro rápido antes de parsear
            continue
        c = json.loads(line)
        if c.get("lang") not in languages or c.get("digital") or c.get("layout") in SKIP_LAYOUTS:
            continue
        set_langs.setdefault(c["set"], set()).add(c["lang"])
        printed = [c.get("printed_name")] + [f.get("printed_name") for f in c.get("card_faces", [])]
        for pn in filter(None, printed):
            key = (norm_name(pn), c["name"], c["lang"])
            counts[key] = counts.get(key, 0) + 1
        if c.get("image_status") == "highres_scan" and c.get("printed_name"):
            samples.append((c["id"], c["lang"], c["name"], c["printed_name"], c["set"],
                            c["collector_number"], c.get("released_at")))
    with open(os.path.join(DATA_DIR, "foreign_printings.csv"), "w", newline="", encoding="utf-8") as f:
        import csv
        w = csv.writer(f)
        w.writerow(["id", "lang", "name", "printed_name", "set_code", "collector_number", "released_at"])
        w.writerows(samples)
    # Hay algún error en los datos ("Isla" -> Plains en una impresión): por cada
    # nombre traducido se queda la traducción mayoritaria, con todos sus idiomas (algunos
    # nombres se escriben igual en dos, como en español y portugués).
    # Si en dos idiomas nombra cartas distintas ("Apagar": Snuff Out en español, Erase en
    # portugués), gana el idioma que va antes en la lista (el español primero).
    best = {}
    langs = {}
    for (norm, name, lang), n in counts.items():
        by_name = best.setdefault(norm, {}).setdefault(lang, {})
        by_name[name] = by_name.get(name, 0) + n
        langs.setdefault((norm, name), {})[lang] = n
    # Pero dos cartas pueden llamarse igual de verdad ("Vínculo vital": Lifelink y la Creature
    # Bond de 4ª edición, 2 impresiones cada una): se guardan también las que aparecen en al
    # menos 2 impresiones y un 10 % de las de la mayoritaria; entonces la ilustración decide.
    # Los errores de datos son pocos frente a la buena ("Isla": 415 Island, 4 Plains).
    result = set()
    for norm, by_lang in best.items():
        by_name = by_lang[min(by_lang, key=languages.index)]
        top = max(by_name, key=by_name.get)
        for name, n in by_name.items():
            if name == top or (n >= 2 and n * 10 >= by_name[top]):
                seen = langs[(norm, name)]
                result.add((norm, name, ",".join(sorted(seen, key=seen.get, reverse=True))))
    return result, set_langs


def load_art_signatures():
    """illustration_id -> (id, miniatura) de data/art_signatures.csv, si existe."""
    path = os.path.join(DATA_DIR, "art_signatures.csv")
    if not os.path.exists(path):
        return {}
    import csv
    with open(path, encoding="utf-8") as f:
        return {r["illustration_id"]: (i, bytes.fromhex(r["thumb"]))
                for i, r in enumerate(csv.DictReader(f), 1) if r.get("thumb")}


def load_set_symbols():
    """Símbolos de referencia de data/set_symbols.json (tools/build_set_symbols.py), si existe."""
    path = os.path.join(DATA_DIR, "set_symbols.json")
    if not os.path.exists(path):
        return [], []
    with open(path) as f:
        data = json.load(f)
    refs = [(*key.split("|"), v["w"], v["h"], bytes.fromhex(v["rgb"])) for key, v in data["refs"].items()]
    kind = {code: "none" for code in data["no_symbol"]} | {code: "other" for code in data["other_symbol"]}
    icons = [(code, icon, kind.get(code, "own")) for code, icon in data["icons"].items()]
    return refs, icons


def add_oracle(db, jsonl_path):
    """
    Tabla oracle: coste de maná, valor de maná y tipo de cada carta (de su cara frontal),
    para la curva y los tipos de una lista de mazo. Solo cartas que están en el catálogo.
    La app funciona sin ella (catálogos anteriores): no muestra curva.
    """
    known = {n for (n,) in db.execute("SELECT name FROM legality")}
    db.executescript(
        """
        DROP TABLE IF EXISTS oracle;
        CREATE TABLE oracle (
            name TEXT PRIMARY KEY,       -- cards.name
            cmc REAL NOT NULL,           -- valor de maná (de la cara frontal en las cartas de dos caras)
            mana_cost TEXT NOT NULL,     -- "{1}{R}" de la cara frontal; "" sin coste
            type TEXT NOT NULL,          -- línea de tipo de la cara frontal ("Legendary Creature — Goblin")
            identity TEXT NOT NULL       -- identidad de color ("WUBRG" en orden; "" = incolora), para Commander
        ) WITHOUT ROWID;
        """
    )
    rows = {}
    for line in jsonl(jsonl_path):
        c = json.loads(line)
        name = c.get("name")
        if name not in known or name in rows:
            continue
        face = (c.get("card_faces") or [c])[0]
        cmc = c.get("cmc")
        if cmc is None:
            cmc = face.get("cmc", 0)
        rows[name] = (name, float(cmc), face.get("mana_cost") or c.get("mana_cost") or "",
                      face.get("type_line") or c.get("type_line") or "",
                      "".join(x for x in "WUBRG" if x in (c.get("color_identity") or [])))
    db.executemany("INSERT INTO oracle VALUES (?,?,?,?,?)", rows.values())
    print(f"oracle: {len(rows)} cartas")


def build(jsonl_path, updated_at, extra_names, set_langs):
    arts = load_art_signatures()
    symbols, symbol_kinds = load_set_symbols()
    art_ids = {ill: v[0] for ill, v in arts.items()}
    set_info = fetch_sets()
    os.makedirs(os.path.dirname(OUT_PATH), exist_ok=True)
    tmp = OUT_PATH + ".tmp"
    if os.path.exists(tmp):
        os.remove(tmp)
    db = sqlite3.connect(tmp)
    db.executescript(
        """
        CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT);
        CREATE TABLE sets (
            code TEXT PRIMARY KEY,       -- en minúsculas, como Scryfall
            name TEXT NOT NULL,
            released_at TEXT,
            set_type TEXT,               -- core, expansion, masters, promo...
            printed_size INTEGER,        -- el "/274" impreso en la carta
            langs TEXT NOT NULL          -- otros idiomas en que se imprimió ("fr,de"; "" = solo inglés)
        );
        CREATE TABLE cards (
            id TEXT PRIMARY KEY,         -- uuid de Scryfall
            name TEXT NOT NULL,          -- nombre completo ("A // B" en dobles)
            set_code TEXT NOT NULL,
            collector_number TEXT NOT NULL,
            number_norm TEXT NOT NULL,   -- sin ceros a la izquierda
            rarity TEXT,
            released_at TEXT,
            finishes INTEGER NOT NULL,   -- bits: 1 normal, 2 foil, 4 etched
            promo INTEGER NOT NULL,
            lang TEXT NOT NULL,          -- "en" salvo impresiones que no existen en inglés
            colors TEXT NOT NULL,        -- "WUBRG" en ese orden; "" = incolora
            usd REAL, usd_foil REAL, eur REAL, eur_foil REAL,
            art_id INTEGER,              -- arts.id, solo si la carta tiene varias ilustraciones
            style TEXT NOT NULL,         -- cómo va impreso el símbolo (symbol_style)
            cm_id INTEGER,               -- idProduct de Cardmarket (para su guía de precios)
            border TEXT NOT NULL         -- borde: b negro, w blanco, n sin borde, s plateado, g dorado, y amarillo
        );
        CREATE TABLE arts (
            id INTEGER PRIMARY KEY,
            thumb BLOB NOT NULL          -- 16×12 RGB, 4 bits/canal (tools/build_art_signatures.py)
        );
        CREATE TABLE symbols (
            set_code TEXT NOT NULL,
            rarity TEXT NOT NULL,
            style TEXT NOT NULL,         -- cards.style
            w INTEGER NOT NULL,          -- con la carta a 400 px de ancho
            h INTEGER NOT NULL,
            rgb BLOB NOT NULL,           -- w×h×3 bytes (tools/build_set_symbols.py)
            PRIMARY KEY (set_code, rarity, style)
        ) WITHOUT ROWID;
        CREATE TABLE set_icons (
            set_code TEXT PRIMARY KEY,
            icon TEXT,                   -- icono de Scryfall; ediciones con el mismo no se distinguen
            kind TEXT NOT NULL           -- "own"; "none": sin símbolo; "other": imprime el de otra edición
        );
        CREATE TABLE legality (
            name TEXT PRIMARY KEY,       -- cards.name
            bits INTEGER NOT NULL        -- 2 bits por formato (legality_bits)
        ) WITHOUT ROWID;
        CREATE TABLE names (
            norm TEXT NOT NULL,          -- nombre normalizado de una cara
            name TEXT NOT NULL,          -- cards.name al que corresponde
            lang TEXT NOT NULL,          -- "en" o los idiomas del nombre traducido ("es,pt" si se escribe igual)
            PRIMARY KEY (norm, name)
        ) WITHOUT ROWID;
        """
    )

    sets = {}
    rows = []
    names = set()
    legality = {}
    kept = skipped = 0
    for line in jsonl(jsonl_path):
        c = json.loads(line)
        if (
            c.get("digital")
            or "paper" not in c.get("games", [])
            or c.get("layout") in SKIP_LAYOUTS
            or c.get("set_type") in ("token", "memorabilia", "minigame")
        ):
            skipped += 1
            continue
        kept += 1
        p = c.get("prices", {})
        finishes = sum(FINISH_BITS.get(x, 0) for x in c.get("finishes", []))
        rows.append((
            c["id"], c["name"], c["set"], c["collector_number"],
            norm_number(c["collector_number"]), c.get("rarity"), c.get("released_at"),
            finishes, 1 if c.get("promo") else 0, c.get("lang", "en"),
            price(p, "usd"), price(p, "usd_foil"), price(p, "eur"), price(p, "eur_foil"),
            art_ids.get(c.get("illustration_id") or (c.get("card_faces") or [{}])[0].get("illustration_id")),
            card_colors(c), symbol_style(c), c.get("cardmarket_id"),
            {"black": "b", "white": "w", "borderless": "n", "silver": "s", "gold": "g", "yellow": "y"}.get(
                c.get("border_color"), "b"),
        ))
        sets.setdefault(c["set"], (c["set"], c["set_name"], c.get("released_at")))
        # La legalidad es de la carta, no de la impresión: basta una.
        if c.get("lang", "en") == "en" or c["name"] not in legality:
            legality[c["name"]] = legality_bits(c)
        # "_____ Goblin" (Unfinity) se normalizaría a "goblin" y casaría con cualquier
        # carta de goblin: los nombres con huecos solo se encuentran a mano o por número.
        if "_" not in c["name"]:
            names.add((norm_name(c["name"]), c["name"]))
            for face in c.get("card_faces", []):
                names.add((norm_name(face["name"]), c["name"]))

    db.executemany(
        "INSERT INTO cards (id,name,set_code,collector_number,number_norm,rarity,released_at,"
        "finishes,promo,lang,usd,usd_foil,eur,eur_foil,art_id,colors,style,cm_id,border) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
        rows,
    )
    db.executemany("INSERT INTO arts VALUES (?,?)", arts.values())
    db.executemany("INSERT INTO symbols VALUES (?,?,?,?,?,?)", symbols)
    db.executemany("INSERT INTO set_icons VALUES (?,?,?)", symbol_kinds)
    db.executemany(
        "INSERT INTO sets VALUES (?,?,?,?,?,?)",
        [(*v, *set_info.get(v[0], (None, None)), ",".join(sorted(set_langs.get(v[0], ()))))
         for v in sets.values()],
    )
    # Alias en otros idiomas, solo de cartas que están en el catálogo.
    # Un alias nunca tapa un nombre inglés que se escriba igual.
    known = {n for _, n in names}
    english_norms = {norm for norm, _ in names}
    foreign = {(norm, n, lang) for norm, n, lang in extra_names if n in known and norm and norm not in english_norms}
    db.executemany("INSERT OR IGNORE INTO names VALUES (?,?,'en')", names)
    db.executemany("INSERT OR IGNORE INTO names VALUES (?,?,?)", foreign)
    db.executemany("INSERT INTO legality VALUES (?,?)", legality.items())
    add_oracle(db, jsonl_path)
    db.executescript(
        """
        CREATE INDEX cards_set_number ON cards (set_code, number_norm);
        CREATE INDEX cards_name ON cards (name);
        """
    )
    db.executemany(
        "INSERT INTO meta VALUES (?,?)",
        [
            ("schema_version", str(SCHEMA_VERSION)),
            ("built_at", time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())),
            ("prices_updated_at", updated_at),
        ],
    )
    db.commit()
    db.execute("VACUUM")
    db.close()
    os.replace(tmp, OUT_PATH)

    size_mb = os.path.getsize(OUT_PATH) / 1e6
    print(f"Cartas: {kept} (descartadas {skipped}) | ediciones: {len(sets)} | nombres: {len(names)}"
          f" + {len(foreign)} alias en otros idiomas | huellas de ilustración: {len(arts)}"
          f" | símbolos de edición: {len(symbols)}")
    print(f"Generado {OUT_PATH} ({size_mb:.1f} MB)")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--refresh", action="store_true", help="volver a descargar los datos")
    ap.add_argument("--languages", default="es,fr,de,it,pt",
                    help="idiomas de los nombres alternativos, separados por comas ('' para ninguno)")
    ap.add_argument("--oracle-only", action="store_true",
                    help="solo añadir o rehacer la tabla oracle del catálogo ya generado")
    args = ap.parse_args()
    if args.oracle_only:
        # El fichero con que se generó el catálogo (el más reciente de data/), sin descargar nada.
        path = max(glob.glob(os.path.join(DATA_DIR, "default-cards-*.jsonl.gz")))
        db = sqlite3.connect(OUT_PATH)
        add_oracle(db, path)
        db.commit()
        db.execute("VACUUM")
        db.close()
        print(f"{OUT_PATH}: {os.path.getsize(OUT_PATH) / 1e6:.1f} MB")
        return
    path, updated_at = download_bulk("default_cards", args.refresh)
    languages = [x for x in args.languages.split(",") if x]
    extra, set_langs = foreign_names(download_bulk("all_cards", args.refresh)[0], languages) if languages else (set(), {})
    build(path, updated_at, extra, set_langs)


if __name__ == "__main__":
    sys.exit(main())
