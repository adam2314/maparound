# Drone no-fly zones (plan)

Status (2026-12-18): a plan only, nothing built.
- **Blocked on:** the official zones come only as a PDF on gov.il, which refuses scripts. It has
  to be downloaded in a browser (step 1).
- **Order:** Israel first; the world later (step 5).

## Goal

A **Drone zones** data layer (Layers → Data → Aviation), on the web and the phones, for flying a
drone on a trip:
- **On the map:** where drones may not fly, where they need a permit, and where flying is
  restricted (by height or by hours), each kind in its colour.
- **Tapping a zone:** its name, what it means for a drone, its height limits, when it's active,
  and the source with its date.
- **Tapping anywhere:** "Can I fly here?", the zones covering that point.
- **Always on screen:** the warning that it isn't the official check. The Civil Aviation
  Authority's DronesIL app and the day's NOTAMs are.

## What we found

### The official source: AIP chapter A-17

The Civil Aviation Authority's domestic AIP (פמ"ת פנים ארצי), chapter A-17, is the binding list.
Its newest update in December 2026 is 2/26, from November 2026. Per its annexes (as the
community project below reads them):
- **Annex B:** prohibited, restricted and danger areas (LLP, LLR, LLD), with their coordinates
  and height limits.
- **Annex C:** areas prohibited to drones (כטב"ם).
- **Drone flying areas:** some danger areas are places set aside for flying drones, such as
  "הטסת רחפנים עתלית" and "הטסת רחפנים גלילות דרום".
- **Annex D:** fixed obstacles. **Annex E:** height limits over 542 nature reserves, by name
  only, with no coordinates.

The chapter says these areas are also published as geographic layers to download from the
Authority's site. We couldn't find them: gov.il refuses scripts (HTTP 403), and no other copy
was found.

- **Address:** `https://www.gov.il/BlobFolder/guide/aip/he/aip_א'-17.pdf`. It opens in a
  browser; scripts are refused, and we don't get round that.
- **Updated:** a few times a year, at the AIRAC dates.
- **Rights:** the coordinates and limits are facts from a government publication. The credit
  will be "Civil Aviation Authority of Israel, AIP A-17 (update 2/26)". Ask the Authority if the
  app is to bundle them commercially.

### Temporary restrictions (NOTAMs)

- **Where:** the Israel Airports Authority's listing at `https://brin.iaa.gov.il/aeroinfo`
  (HTML, no login), which also has METAR and TAF.
- **Why it matters:** NOTAMs close airspace for days or weeks, wartime closures included. A map
  without them can say a place is open when it isn't.
- **Terms:** none found. Ask the Airports Authority before the pipeline reads it hourly.

### On data.gov.il (open, CC BY, readable by the API)

The Ministry of Transport's `airport` (8), `airstrip` (25) and `helipad` (21 hospital helipads)
datasets are the zones around them, in ITM. A helipad's zone is a 500 m circle, and Herzliya's a
5 km one. But they're **building restriction zones** (planning limits on building heights), not
drone rules, so they mustn't be shown as no-fly zones. At most they're context.
- The tables (names, areas) come through the API.
- The shapes are in SHP/KMZ files, whose download address refuses scripts (as the CSV's did for
  the cell sites); a browser download works.

### Nature reserves and national parks

The Nature and Parks Authority requires a permit to fly over its reserves and parks
(`parks.org.il/new/tisa/`). Their outlines are on data.gov.il as files, behind the same block on
scripts. This is a layer of its own: "permit needed".

### Others

- **Community project:** `nadaval56/airspace` builds Israel's airspace map from A-17 and the
  NOTAMs. It's updated daily but has no licence, so we can't reuse its code or files.
- **DronesIL:** the Authority's official app. It's the check a pilot must make; the app links
  to it.
- **DJI's geo map:** proprietary.

### The world (later)

- **Europe:** UAS geographical zones published by each country's authority in the ED-269 format
  (EU regulation 2019/947). Many are open data; canfly.io gathers them.
- **US:** the FAA's UAS Facility Maps, public domain.
- **UK:** NATS publishes its drone restriction zones.

## Steps

### 1. The zones file (a tool script, by hand at each A-17 update)

- Download A-17 in a browser and save it.
- `tools/drones/make_zones.py <the PDF>` reads annexes B and C. Each zone gets:
  - its id (LLP/LLR/LLD and number), name, and kind: prohibited, restricted, danger, closed to
    drones, or drone flying area;
  - its height limits, and its hours where given;
  - its outline: corner points in degrees, minutes and seconds, circles (a centre and a
    radius), and arcs.
- It writes `drone_zones.json` (bundled in the app, about 100–300 kB), with the update number
  and date.
- Check the outlines by hand against the PDF's map (annex A) and DronesIL, for Tel Aviv, the
  Ben Gurion area, Eilat and the north.

### 2. The layer (app)

- **Where:** `DataKind.DRONES` (in `PHONES` too), and a leaf under a new Aviation branch:
  "Drone zones (Israel)".
- **Colours:**
  - prohibited and closed to drones: red, filled;
  - restricted: orange;
  - danger: yellow, outline only;
  - drone flying areas: green.
- **Labels:** the zone's name and its height limits (in the unit chosen).
- **The legend** shows and hides each kind. Its note carries the AIP update and date, and "Not
  the official check: see DronesIL and today's NOTAMs".
- **Tapping a zone:** a card with the zone's id and name, its kind in plain words, its height
  limits, its hours, and the source. When several zones overlap, all of them are listed.
- **Tapping elsewhere** with the layer on: a "Can I fly here?" card listing the zones at that
  point (or "none in A-17", with the warning).

### 3. Nature reserves (permit needed)

- Their outlines, downloaded by hand from data.gov.il, into a second bundled file.
- Shown in the same layer as "permit needed (Nature and Parks Authority)".
- A-17's annex E heights are added by name where the names match.

### 4. NOTAMs (pipeline, hourly)

- Once the Airports Authority's terms allow it, a my-pipeline job reads `brin.iaa.gov.il/aeroinfo`.
- It keeps the NOTAMs that close or restrict airspace, works out their areas and times, and
  publishes a small JSON file on a branch, as the transit file is.
- The layer shows them hatched, "until <time>", above the permanent zones.

### 5. The world

- **Europe:** the ED-269 files from each country's authority, checked and converted by the
  pipeline monthly.
- **The US:** the FAA's UAS Facility Maps.
- Each country only once its source and terms are checked.

## Decisions for the user

1. **The PDF:** download A-17 in a browser now and at each update. Or ask the Civil Aviation
   Authority (via the AIP's contact) for the geographic layers its chapter mentions.
2. **Nature reserves** (step 3): in the first version, or later?
3. **NOTAMs** (step 4): ask the Airports Authority first, or leave them to DronesIL?
4. **Wording:** "Drone zones" or "No-fly zones (drones)", and how strong the warning is.
