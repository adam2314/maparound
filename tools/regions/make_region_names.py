"""The Hebrew names of the regions MapAround has maps of: shared/.../data/RegionNamesHe.kt.

    python tools/regions/make_region_names.py index-v1-nogeom.json catalog.json RegionNamesHe.kt [--cache answers.json]

Inputs: Geofabrik's index of download regions (https://download.geofabrik.de/index-v1-nogeom.json:
their paths, English names and ISO 3166 codes) and MapAround's catalog.json (my-pipeline's
catalog branch: its maps, some of them cut out of a bigger region, and their folders). Every
path of either gets a name.

A name is Hebrew Wikipedia's (its article's title without what's in brackets, else the item's
Hebrew label) for the Wikidata item with the region's ISO 3166 code, or else for its English
Wikipedia article (ENWIKI below, else Geofabrik's name; redirects followed). HEBREW below,
written by hand, wins over both: Geofabrik's own groupings, regions Hebrew Wikipedia has no
article on, and names that read better shorter. A part of a region cut into several
("new-zealand-1") is its region's name and its number. A region with no name in the end is
listed, and the app shows its English one.

--cache keeps Wikidata's and Wikipedia's answers between runs (re-run without it to refresh).
"""
import json
import re
import sys
import time
import urllib.parse
import urllib.request

AGENT = "make_region_names.py (MapAround: Hebrew names of map regions)"
WIKIDATA = "https://query.wikidata.org/sparql"
ENWIKI = "https://en.wikipedia.org/w/api.php"
GEOFABRIK = "https://download.geofabrik.de/"

# English Wikipedia's article for a region whose Geofabrik name isn't its title.
ENWIKI_TITLE = {
    "asia/sea": "Southeast Asia",
    "australia-oceania/australia/new-south-wales": "New South Wales",
    "europe/czech-republic/praha": "Prague",
    "europe/czech-republic/stredocesky": "Central Bohemian Region",
    "europe/czech-republic/vysocina": "Vysočina Region",
    "europe/germany/baden-wuerttemberg": "Baden-Württemberg",
    "europe/germany/bayern": "Bavaria",
    "europe/germany/bayern/mittelfranken": "Middle Franconia",
    "europe/germany/bayern/niederbayern": "Lower Bavaria",
    "europe/germany/bayern/oberbayern": "Upper Bavaria",
    "europe/germany/bayern/oberfranken": "Upper Franconia",
    "europe/germany/bayern/oberpfalz": "Upper Palatinate",
    "europe/germany/bayern/schwaben": "Swabia (Bavaria)",
    "europe/germany/bayern/unterfranken": "Lower Franconia",
    "europe/germany/hessen": "Hesse",
    "europe/germany/mecklenburg-vorpommern": "Mecklenburg-Vorpommern",
    "europe/germany/niedersachsen": "Lower Saxony",
    "europe/germany/nordrhein-westfalen": "North Rhine-Westphalia",
    "europe/germany/rheinland-pfalz": "Rhineland-Palatinate",
    "europe/germany/sachsen": "Saxony",
    "europe/germany/sachsen-anhalt": "Saxony-Anhalt",
    "europe/germany/thueringen": "Thuringia",
    "europe/united-kingdom/england/durham": "County Durham",
    "europe/united-kingdom/england/west-midlands": "West Midlands (county)",
    "north-america/canada/nunavut/kitikmeot": "Kitikmeot Region",
    "north-america/canada/nunavut/kivalliq": "Kivalliq Region",
    "north-america/canada/nunavut/qikiqtaaluk": "Qikiqtaaluk Region",
    "russia/central-fed-district": "Central Federal District",
    "russia/far-eastern-fed-district": "Far Eastern Federal District",
    "russia/north-caucasus-fed-district": "North Caucasian Federal District",
    "russia/northwestern-fed-district": "Northwestern Federal District",
    "russia/siberian-fed-district": "Siberian Federal District",
    "russia/south-fed-district": "Southern Federal District",
    "russia/ural-fed-district": "Ural Federal District",
    "russia/volga-fed-district": "Volga Federal District",
    "russia/kaliningrad": "Kaliningrad Oblast",
    "south-america/brazil/centro-oeste": "Central-West Region, Brazil",
    "south-america/brazil/nordeste": "Northeast Region, Brazil",
    "south-america/brazil/norte": "North Region, Brazil",
    "south-america/brazil/sudeste": "Southeast Region, Brazil",
    "south-america/brazil/sul": "South Region, Brazil",
    "asia/japan/chubu": "Chūbu region",
    "asia/japan/chugoku": "Chūgoku region",
    "asia/japan/hokkaido": "Hokkaido",
    "asia/japan/kansai": "Kansai region",
    "asia/japan/kanto": "Kantō region",
    "asia/japan/kyushu": "Kyushu",
    "asia/japan/shikoku": "Shikoku",
    "asia/japan/tohoku": "Tōhoku region",
    "asia/indonesia/java": "Java",
    "asia/indonesia/kalimantan": "Kalimantan",
    "asia/indonesia/maluku": "Maluku Islands",
    "asia/indonesia/nusa-tenggara": "Lesser Sunda Islands",
    "asia/indonesia/papua": "Western New Guinea",
    "asia/indonesia/sulawesi": "Sulawesi",
    "asia/indonesia/sumatra": "Sumatra",
    "asia/china/tibet": "Tibet Autonomous Region",
    "asia/china/inner-mongolia": "Inner Mongolia",
    "asia/china/guangxi": "Guangxi",
    "asia/china/ningxia": "Ningxia",
    "asia/china/xinjiang": "Xinjiang",
    "asia/china/hong-kong": "Hong Kong",
    "asia/china/macau": "Macau",
    "europe/france/auvergne": "Auvergne (region)",
    "europe/france/bretagne": "Brittany (administrative region)",
    "europe/france/provence-alpes-cote-d-azur": "Provence-Alpes-Côte d'Azur",
    "europe/france/reunion": "Réunion",
    "europe/spain/galicia": "Galicia (Spain)",
    "central-america/curacao": "Curaçao",
    "central-america/saint-barthelemy": "Saint Barthélemy",
    "central-america/saint-martin": "Collectivity of Saint Martin",
}

# Hebrew written here: wins over Wikipedia's.
HEBREW = {
    # The top folders (Geofabrik's continents).
    "africa": "אפריקה",
    "antarctica": "אנטארקטיקה",
    "asia": "אסיה",
    "australia-oceania": "אוסטרליה ואוקיאניה",
    "central-america": "מרכז אמריקה",
    "europe": "אירופה",
    "north-america": "צפון אמריקה",
    "russia": "רוסיה",
    "south-america": "דרום אמריקה",
    "world": "העולם",
    "world/world": "העולם",
    # Regions of several countries, and other groupings of Geofabrik's.
    "africa/senegal-and-gambia": "סנגל וגמביה",
    "africa/south-africa-and-lesotho": "דרום אפריקה ולסוטו",
    "africa/canary-islands": "האיים הקנריים",
    "africa/comores": "קומורו",
    "asia/gcc-states": "מדינות המפרץ",
    "asia/israel-and-palestine": "ישראל",
    "asia/malaysia-singapore-brunei": "מלזיה, סינגפור וברוניי",
    "asia/sea": "דרום-מזרח אסיה",
    "central-america/haiti-and-domrep": "האיטי והרפובליקה הדומיניקנית",
    "europe/alps": "האלפים",
    "europe/britain-and-ireland": "בריטניה ואירלנד",
    "europe/dach": "גרמניה, אוסטריה ושווייץ",
    "europe/great-britain": "בריטניה הגדולה",
    "europe/guernsey-jersey": "גרנזי וג'רזי",
    "europe/ireland-and-northern-ireland": "אירלנד וצפון אירלנד",
    "australia-oceania/american-oceania": "אוקיאניה האמריקנית",
    "australia-oceania/amsterdam-and-saint-paul-islands": "איי אמסטרדם וסן פול",
    "australia-oceania/kerguelen-islands": "איי קרגלן",
    "north-america/us-midwest": "המערב התיכון של ארצות הברית",
    "north-america/us-northeast": "צפון-מזרח ארצות הברית",
    "north-america/us-pacific": "ארצות הברית באוקיינוס השקט",
    "north-america/us-south": "דרום ארצות הברית",
    "north-america/us-west": "מערב ארצות הברית",
    "north-america/us": "ארצות הברית",
    "north-america/us/california/norcal": "צפון קליפורניה",
    "north-america/us/california/socal": "דרום קליפורניה",
    "europe/norway/nord-norge": "צפון נורווגיה",
    "europe/norway/ostlandet": "מזרח נורווגיה",
    "europe/norway/sorlandet": "דרום נורווגיה",
    "europe/norway/trondelag": "טרנדלאג",
    "europe/norway/vestlandet": "מערב נורווגיה",
    "europe/norway/svalbard-janmayen": "סבאלבארד ויאן מאיין",
    "europe/italy/centro": "מרכז איטליה",
    "europe/italy/isole": "סיציליה וסרדיניה",
    "europe/italy/nord-est": "צפון-מזרח איטליה",
    "europe/italy/nord-ovest": "צפון-מערב איטליה",
    "europe/italy/sud": "דרום איטליה",
    "asia/india/central-zone": "מרכז הודו",
    "asia/india/eastern-zone": "מזרח הודו",
    "asia/india/north-eastern-zone": "צפון-מזרח הודו",
    "asia/india/northern-zone": "צפון הודו",
    "asia/india/southern-zone": "דרום הודו",
    "asia/india/western-zone": "מערב הודו",
    "europe/czech-republic/stredocesky": "מרכז בוהמיה ופראג",
    "australia-oceania/australia/new-south-wales": "ניו סאות' ויילס",
    "europe/germany/baden-wuerttemberg/freiburg-regbez": "מחוז פרייבורג",
    "europe/germany/baden-wuerttemberg/karlsruhe-regbez": "מחוז קרלסרואה",
    "europe/germany/baden-wuerttemberg/stuttgart-regbez": "מחוז שטוטגרט",
    "europe/germany/baden-wuerttemberg/tuebingen-regbez": "מחוז טיבינגן",
    "europe/germany/nordrhein-westfalen/arnsberg-regbez": "מחוז ארנסברג",
    "europe/germany/nordrhein-westfalen/detmold-regbez": "מחוז דטמולד",
    "europe/germany/nordrhein-westfalen/duesseldorf-regbez": "מחוז דיסלדורף",
    "europe/germany/nordrhein-westfalen/koeln-regbez": "מחוז קלן",
    "europe/germany/nordrhein-westfalen/muenster-regbez": "מחוז מינסטר",
    "north-america/canada/british-columbia/interior-admreg": "פנים קולומביה הבריטית",
    "north-america/canada/british-columbia/island-admreg": "האי ונקובר והחוף",
    "north-america/canada/british-columbia/kootenay-admreg": "קוטני",
    "north-america/canada/british-columbia/north-admreg": "צפון קולומביה הבריטית",
    "north-america/canada/british-columbia/okanagan-admreg": "אוקנגן",
    "north-america/canada/british-columbia/southcoast-admreg": "החוף הדרומי של קולומביה הבריטית",
    "europe/united-kingdom/england/east-yorkshire-with-hull": "מזרח יורקשייר והאל",
    "europe/germany/bayern/mittelfranken": "פרנקוניה התיכונה",
    "europe/germany/bayern/oberbayern": "בוואריה העילית",
    "europe/germany/bayern/schwaben": "שוואביה",
    "europe/germany/bayern/unterfranken": "פרנקוניה התחתית",
    "europe/kosovo": "קוסובו",
    "europe/france/auvergne": "אוברן",
    "north-america/canada/nunavut/kitikmeot": "קיטיקמאוט",
    "north-america/canada/nunavut/kivalliq": "קיוואליק",
    "north-america/canada/nunavut/qikiqtaaluk": "קיקיקטאלוק",
    "south-america/brazil/centro-oeste": "מרכז-מערב ברזיל",
    "central-america/saba-and-sint-eustatius": "סבה וסנט אוסטטיוס",
    # Wikipedia's names that are too formal or not the place's for a list of maps.
    "asia/china": "סין",
    "asia/china/tibet": "טיבט",
    "europe/netherlands": "הולנד",
    "europe/poland/malopolskie": "פולין הקטנה",
    "europe/poland/wielkopolskie": "פולין הגדולה",
    "australia-oceania/ile-de-clipperton": "קליפרטון",
    "australia-oceania/pitcairn-islands": "איי פיטקרן",
    "australia-oceania/australia/norfolk-island": "האי נורפוק",
    "north-america/us/us-virgin-islands": "איי הבתולה של ארצות הברית",
    "russia/crimean-fed-district": "קרים",
    "south-america/brazil/nordeste": "צפון-מזרח ברזיל",
    "south-america/brazil/norte": "צפון ברזיל",
    "south-america/brazil/sudeste": "דרום-מזרח ברזיל",
    "south-america/brazil/sul": "דרום ברזיל",
}

# "new-zealand-1": a part of a region cut into several.
PART = re.compile(r"^(.*)-(\d+)$")


def paths_from(index, catalog):
    """{path: (English name, [ISO codes])}: every region of Geofabrik's and every map and folder of the catalog."""
    out = {}
    for f in index["features"]:
        p = f["properties"]
        path = p["urls"]["pbf"].removeprefix(GEOFABRIK).rsplit("/", 1)[0]  # path/name/name-latest.osm.pbf
        out[path] = (p["name"], p.get("iso3166-1:alpha2", []) + p.get("iso3166-2", []))
    for m in catalog["maps"]:
        parts = m["path"].removesuffix(".map").split("/")
        for i in range(1, len(parts) + 1):
            out.setdefault("/".join(parts[:i]), ("", []))
    return out


def post(url, data):
    req = urllib.request.Request(url, data=urllib.parse.urlencode(data).encode(), headers={"User-Agent": AGENT})
    for attempt in range(4):
        try:
            with urllib.request.urlopen(req, timeout=120) as r:
                return json.load(r)
        except Exception as e:  # a busy service: wait and ask again
            if attempt == 3:
                raise
            print(f"  {e}; again in {20 * (attempt + 1)} s", file=sys.stderr)
            time.sleep(20 * (attempt + 1))


def by_codes(codes):
    """{ISO code: (Hebrew Wikipedia's title, Hebrew label)} from Wikidata."""
    out = {}
    codes = sorted(set(codes))
    for i in range(0, len(codes), 150):
        values = " ".join(json.dumps(c) for c in codes[i:i + 150])
        q = f"""
SELECT ?code ?he ?label WHERE {{
  VALUES ?code {{ {values} }}
  {{ ?item wdt:P297 ?code }} UNION {{ ?item wdt:P300 ?code }}
  OPTIONAL {{ ?w schema:about ?item ; schema:isPartOf <https://he.wikipedia.org/> ; schema:name ?he }}
  OPTIONAL {{ ?item rdfs:label ?label FILTER(LANG(?label) = "he") }}
}}"""
        rows = post(WIKIDATA, {"query": q, "format": "json"})["results"]["bindings"]
        for r in rows:
            c = r["code"]["value"]
            he, label = r.get("he", {}).get("value"), r.get("label", {}).get("value")
            old = out.get(c)
            if old is None or (he and not old[0]):  # an item with an article first (codes reused by older items)
                out[c] = (he, label)
    return out


def by_titles(titles):
    """{English Wikipedia title: Hebrew Wikipedia's title} through the articles' language links."""
    out = {}
    titles = sorted(set(titles))
    for i in range(0, len(titles), 50):
        batch = titles[i:i + 50]
        r = post(ENWIKI, {"action": "query", "titles": "|".join(batch), "prop": "langlinks", "lllang": "he", "lllimit": "max",
                          "redirects": 1, "format": "json", "formatversion": 2})["query"]
        moved = {}
        for k in ("normalized", "redirects"):
            for n in r.get(k, []):
                moved[n["from"]] = n["to"]
        found = {p["title"]: p["langlinks"][0]["title"] for p in r.get("pages", []) if p.get("langlinks")}
        for t in batch:
            to = t
            while to in moved:
                to = moved[to]
            if to in found:
                out[t] = found[to]
    return out


def words(path):
    """The path's last part in words, as the app shows it in English ("antigua-and-barbuda": "Antigua and Barbuda")."""
    small = {"and", "of", "the", "de", "del", "la", "le", "da", "do"}
    ws = path.rsplit("/", 1)[-1].split("-")
    return " ".join(w if i and w in small else w.capitalize() for i, w in enumerate(ws))


def clean(name):
    """Hebrew Wikipedia's title as a name: without what's in brackets ("ויקטוריה (אוסטרליה)")."""
    return re.sub(r"\s*\([^)]*\)", "", name).strip() if name else name


def names(regions, cache):
    codes = cache.get("codes")
    if codes is None:
        codes = cache["codes"] = by_codes(c for _, cs in regions.values() for c in cs)
    wanted = {}
    for path, (en, cs) in regions.items():
        if path in HEBREW or PART.match(path) and PART.match(path).group(1) in regions:
            continue
        if len(cs) == 1 and cs[0] in codes:
            continue
        t = ENWIKI_TITLE.get(path) or re.sub(r"<br\s*/?>.*|\s*\(.*\)", "", en).strip() or words(path)
        if t:
            wanted[path] = t
    titles = cache.get("titles")
    if titles is None or not set(wanted.values()) <= set(titles):
        titles = cache["titles"] = {**(titles or {}), **{t: None for t in wanted.values()}, **by_titles(wanted.values())}
    out, missing = {}, []

    def name(path):
        if path in HEBREW:
            return HEBREW[path]
        m = PART.match(path)
        if m and m.group(1) in regions:
            whole = name(m.group(1))
            return f"{whole} {m.group(2)}" if whole else None
        _, cs = regions.get(path, ("", []))
        if len(cs) == 1 and cs[0] in codes:
            he, label = codes[cs[0]]
            return clean(he) or label
        return clean(titles.get(wanted.get(path)))

    for path in sorted(regions):
        n = name(path)
        if n:
            out[path] = n
        else:
            missing.append(path)
    return out, missing


KOTLIN = '''package app.maparound.data

// Made by tools/regions/make_region_names.py (Geofabrik's regions, Hebrew Wikipedia's names): don't edit by hand.

/** The regions' Hebrew names by path ("europe/germany/bayern"): [MapNames] shows them in Hebrew. */
internal object RegionNamesHe {
    private val all: Map<String, String> by lazy {
        HashMap<String, String>(%(count)d * 2).apply {
            for (part in parts) for (line in part.lineSequence()) {
                val tab = line.indexOf('\\t')
                if (tab > 0) put(line.substring(0, tab), line.substring(tab + 1))
            }
        }
    }

    operator fun get(path: String): String? = all[path]

    /** Every path named. */
    val paths: Set<String> get() = all.keys

    // "path<tab>name" lines, a string a continent (a class file's strings stay short).
    private val parts = listOf(
%(parts)s
    )
}
'''


def kotlin(out):
    by_top = {}
    for path, n in sorted(out.items()):
        by_top.setdefault(path.split("/")[0], []).append(f"{path}\t{n}")
    parts = []
    for top, lines in by_top.items():
        body = "\n".join(lines)
        assert '"""' not in body and "$" not in body, top
        assert len(body.encode("utf-8")) < 60000, top
        parts.append(f'        """\n{body}\n""",')
    return KOTLIN % {"count": len(out), "parts": "\n".join(parts)}


def main(argv):
    sys.stdout.reconfigure(encoding="utf-8")
    args = [a for a in argv if not a.startswith("--")]
    cache_path = argv[argv.index("--cache") + 1] if "--cache" in argv else None
    if cache_path:
        args.remove(cache_path)
    index_path, catalog_path, dst = args
    regions = paths_from(json.load(open(index_path, encoding="utf-8")), json.load(open(catalog_path, encoding="utf-8")))
    regions.setdefault("world", ("World", []))
    regions.setdefault("world/world", ("World", []))
    cache = {}
    if cache_path:
        try:
            cache = json.load(open(cache_path, encoding="utf-8"))
        except FileNotFoundError:
            pass
    out, missing = names(regions, cache)
    if cache_path:
        json.dump(cache, open(cache_path, "w", encoding="utf-8"), ensure_ascii=False, indent=0)
    open(dst, "w", encoding="utf-8", newline="\n").write(kotlin(out))
    print(f"{len(out)} names, {len(missing)} without one")
    for p in missing:
        print("  no name:", p, "|", regions[p][0])


if __name__ == "__main__":
    main(sys.argv[1:])
