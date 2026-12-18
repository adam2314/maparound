# Mobile networks worldwide (plan)

Status (2026-12-18): a plan only, nothing built.
- **Waiting on:** an OpenCelliD account and its token, saved in my-pipeline as the secret
  `OPENCELLID_TOKEN` (the user's to make: it needs their email). Until then, steps 1–2 can be
  tried on the Hugging Face copy (see below).
- **Before it:** Israel's cell sites layer (Layers → Data → Cellular → Cell sites (Israel), from
  the Ministry of Environmental Protection's register) is built. It stays: it's official and
  complete, and this plan doesn't replace it.

## Goal

Help choose an **eSIM** (or a local SIM) before a trip abroad. An eSIM roams onto one or two of a
country's networks, and its provider lists which ones. What a traveller doesn't know is which
network covers the places they're going. So, a **Mobile networks** data layer for the whole world
(Layers → Data → Cellular), on the web and the phones:
- **Far out:** each network's coverage across a country, one network at a time, or the strongest
  network in each square.
- **Close in:** the cells themselves, coloured by network, labelled 2G, 3G or 4G.
- **"Networks here":** a card ranking the networks for what's on screen ("Vodafone 4G covers 82%
  of it, TIM 74%, WindTre 51%").
- **Along a route:** the same ranking for a planned route, with each network's longest stretch
  without coverage. This is the answer for a jeep or hiking trip.

The app can't say which eSIM to buy: no open data lists the providers' partner networks. The card
says which network to be on; the provider's page says which eSIM uses it. The networks are named
by their brand ("Vodafone", "TIM"), as the providers' pages name them.

## What we found

### OpenCelliD (the source)

- **What:** a crowdsourced database of cells, run by Unwired Labs. The world file,
  `cell_towers.csv.gz`, held 5.5 million cells in October 2026 (about 120 MB). It has the cells
  seen in the last 18 months, rebuilt daily by 02:00 GMT. There are also files per country code
  (MCC) and daily change files.
- **A cell's columns:** radio (GSM, UMTS, LTE, CDMA), mcc, net (the MNC), area, cell, unit, lon,
  lat, range (metres), samples, created, updated (and two deprecated ones).
- **Access:** downloads need a token from a free account:
  `https://opencellid.org/ocid/downloads?token=…&type=full|mcc|diff&file=…`. Each file can be
  downloaded twice a day, which is plenty for a monthly job. The API gives 1,000 credits a day
  per user; we don't need it.
- **Licence:** CC BY-SA 4.0, downloads and API alike. Commercial use is allowed, so it fits the
  GPL app with its commercial licence (Ookla's CC BY-NC-SA doesn't).
  - **Credit on the screen showing it:** "Cell tower data from OpenCellID · CC BY-SA 4.0", with
    links to opencellid.org and the licence.
  - **Changes noted:** for example, "Changes: cells grouped by country and network; coverage
    worked out from their ranges."
  - Our processed files are adapted material, so they're CC BY-SA 4.0 too.
- **Not stated:** whether a free token may feed a pipeline that republishes processed data.
  The licence allows sharing the data; ask Unwired Labs' support about the token before step 2
  publishes anything.
- **A copy without a token:** Hugging Face `yuiseki/opencellid` (CC BY-SA 4.0, not OpenCelliD's
  own). It keeps dated copies of the world file, as CSV and GeoParquet: one from 2026-10-06 was
  confirmed. Good for trying steps 1–2; not for the monthly job.

### What the data can and can't say

- **Crowdsourced:** it shows where volunteers' phones saw cells. Cities are dense, remote areas
  thin, and some countries are nearly empty. Where it shows nothing there may still be coverage,
  so the app must say "no cells seen", not "no coverage".
- **5G is mostly missing:** the format lists GSM, UMTS, LTE and CDMA, and phones often don't
  report 5G cells (5G that leans on 4G hides its cells). Treat it as a 4G-and-older map.
- **Positions and ranges are estimates,** worked out from where phones heard a cell. A position
  can be off by hundreds of metres; the range is about how far it was heard.
- **Virtual operators** (MVNOs) have no cells: they use a host network's, which is the one to
  look for.

### Network names

- **MCC and MNC to country and brand:** Wikipedia's lists of mobile network codes (CC BY-SA),
  for example as the JSON in `cavoq/mcc-mnc-list` (MIT code, Wikipedia's data). Check that their
  brands match the eSIM providers' pages in a few countries.
- **One brand, several codes:** T-Mobile US has many 310/311 codes, for example. The networks are
  grouped by brand within a country.
- **Several country codes:** the US has 310–316 and India 404–406. Some codes are shared across
  a border: 425 is Israel's and also Palestine's (425-05 Jawwal, 425-06 Ooredoo).
- **Unknown codes** are shown as "Network 222-88".

### Other world sources, ruled out

- **GSMA Intelligence and Collins Bartholomew's Mobile Coverage Explorer:** operator coverage,
  but per network only under a paid licence. The free copies (FAO's catalogue) are merged by
  country.
- **Ookla's open data:** CC BY-NC-SA (non-commercial), and not split by network. The Israeli
  Ministry of Communications' Ookla map has no data behind it.
- **The global 1 km coverage raster (2026, CC BY 4.0):** modelled, and per country, not per
  network.
- **beaconDB:** promises public-domain dumps, but has none yet. Worth checking again later.
- **CellMapper, nPerf, Opensignal:** no open data.

## Steps

### 1. The numbers per country (my-pipeline)

A monthly job, `networks.py`, like the transit job:
- Download the world file with the token. If OpenCelliD fails, use the newest Hugging Face copy.
- Name each cell's country and brand.
- **Filters,** each settled by looking at the data:
  - drop cells seen only once (`samples` < 2)?
  - drop impossible ranges (GSM reaches at most 35 km)
  - drop cells far outside their country
- **Write `summary.json`:** per country, its networks, and for each one its cells by generation
  and the share of the country's squares (step 2) it covers.
- **Check by hand:** Italy, Greece, Georgia, Jordan, the US and Thailand, against what's known
  (the operators' own maps, travellers' reports).

### 2. Coverage squares and cells (my-pipeline)

- **Fine squares** of 0.01° (about 1 km).
  - A square is covered by a network when one of its cells reaches its centre, within that
    cell's range, capped by radio type (caps chosen in step 1; urban LTE ranges are small, rural
    GSM ones large).
  - Each covered square keeps the network's best generation.
- **Files:** one per 1° × 1° tile. Each holds every network's covered squares (run-length rows)
  and the cells (position to 1e-4°, network, radio, range).
- **A coarse grid** of 0.1° per country, one file each, for the map zoomed out.
- **Publish:** on an orphan `networks` branch replaced monthly, served by
  raw.githubusercontent.com, which lets browsers read it (CORS), as the transit file is.
  - If the files are too big for a branch (estimate: 100–300 MB in all), use a release's
    assets or the tile server instead.
- Each file carries the licence and the changes note.

### 3. The layer (app)

- **Where:** `DataKind.NETWORKS` (in `PHONES` too) and a leaf under Cellular: "Mobile networks
  (world)". Israel's register stays beside it.
- **Zoomed out:** the coarse grid. Zoomed in (from about zoom 8): the fine squares of the tiles
  in view, read when shown and kept a month, like the terrain tiles.
- **The legend:** the country's networks, each with its colour. Pick one network, or "best in
  each square".
  - Shading by generation: 4G solid, 3G lighter, 2G lightest.
  - The note says what it is: "where phones saw each network's cells (OpenCelliD); none seen
    isn't proof of no coverage".
- **Close in** (about zoom 12): the cells as dots by network, labelled with their generation.
  - Tapping one shows its network, generation, range, how often it was seen, and when last.
- **Drawing the squares:** GeoJSON of each row's runs in a fill layer, or a picture per tile.
  Choose by measuring a dense tile (Tel Aviv, Rome) on the phone and the web.
- **The credit** with the link, in the map's credits and on the cards.

### 4. "Networks here" and along a route (app)

- **For the view:** the card ranks the networks by the share of squares they cover, counted
  among the squares where any network was seen, so sea and empty desert don't count. It gives
  4G alone and any generation.
  - Tapping a network shows it alone on the map.
  - A line under the ranking: "An eSIM uses one or more of these networks: check its provider's
    list for this country."
- **With a route planned:** the share of the route's length each network covers, and its
  longest stretch without (in km). It works offline once the tiles are kept (step 5).

### 5. For the trip (app)

- **Keep a country's files** with its offline map (Offline maps → the country → "Mobile
  networks"), so the layer and the route ranking work abroad without data.
- **Maybe:** the user notes which network their eSIM uses, and the map then shows that one.

## Decisions for the user

1. **Data access:** an OpenCelliD account and the `OPENCELLID_TOKEN` secret in my-pipeline. Or
   start steps 1–2 from the Hugging Face copy.
2. **Wording:** the layer's name ("Mobile networks"?), and saying "cells seen" rather than
   "coverage" wherever the data is thin.
3. **Hosting,** if step 2's files are too big for a branch.
4. **Order:** the route ranking (step 4) before or after the map layer (step 3).
