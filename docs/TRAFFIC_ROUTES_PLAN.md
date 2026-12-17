# Route B and traffic (plan)

Status (2026-12-17):
- Step 1 (route B) built and tested, not committed yet. See "As built" under it.
- Steps 2 to 6 (traffic) wait for the decisions below.

## Goal

- **Route B:** with every route, a second one that's really different, labelled with how it
  compares ("+6 min, via Route 6"). One tap switches to it. It works on all platforms, for every
  profile (car, bike, hike), and offline as well.
- **Traffic:**
  - traffic on the map;
  - arrival times with traffic;
  - jams drawn on the route;
  - the faster way when traffic changes it;
  - while driving: "Faster route found, 7 minutes faster".

## What we found

- **BRouter computes alternatives already** (our copy, 1.7.10: `RoutingContext.alternativeIdx`
  0–3; `alternativeidx` on brouter.de).
  - Alternative *n* is the route found again with a cost added to the links routes 0…n−1 used.
    The cost equals the link's length, so a shared stretch costs double.
  - The engine computes the earlier routes again first: B costs two route computations.
  - Our planner and the web app already send `alternativeidx=0` to brouter.de; the offline router
    never sets it.
- **BRouter's no-go areas can weigh instead of ban** (`OsmNodeNamed.nogoWeight`):
  - a circle or polygon costs the distance driven inside it × the weight;
  - a polyline costs a fixed amount once crossed.
  
  This is a way to give BRouter jams without changing BRouter. Its weak point: a polygon around
  one carriageway can also cover the other direction.
- **No open live traffic exists for Israel.** OpenStreetMap has none. Netivei Israel's cameras and
  sensors feed its own systems. Waze has no public API.
- **Elsewhere there is some** (OSM wiki, "Traffic data", checked June 2026). It's mostly closures,
  roadworks and incidents, and real speeds in only a few places:
  - **Government feeds:**
    - the EU's safety incidents (by law, also free from TomTom and HERE, but only in the EU);
    - the US states' 511;
    - the Netherlands, Germany, Finland, Lithuania, Latvia, Hong Kong.
    
    Each has its own licence, and many need a free registration.
  - **TraFF**: an open, map-neutral format for traffic messages (an event code at coordinates,
    with a road number or name).
    - Navit reads it, experimentally, on Android.
    - RoadEagle (Android, F-Droid) gathers Poland, Lithuania and Latvia into it.
    - Qz turns radio TMC into it.
    - CoMaps has a proposal for traffic in TraFF next to each map download.
  - **OpenConditions**: a young, self-hosted service (AGPL, v0.1) that gathers about 24 public feeds
    (NL, DE, FI, CA, US…) of closures, incidents and some congestion. It serves them as TraFF and as
    exclusions for Valhalla.
  - **Crowdsourced:** nothing open and alive. OpenTraffic is inactive. Magic Earth's crowd traffic
    is its own.
- **The providers**, as their own pages say on 2026-12-17:
  - **TomTom.** Free each month, no card:
    - 20,000 route requests;
    - 200,000 traffic flow and incident tiles;
    - 20,000 traffic-speed (flow segment) requests;
    - 2,500 incident requests.
    
    After that it's about $0.75 per 1,000 routes. TomTom changed its prices on 1 July 2026; the
    details beyond the free allowance aren't on the page.
    - The routing docs say a route may be drawn "on map tiles from TomTom (or other map
      suppliers)". The traffic docs only speak of a TomTom map.
    - Calculate Route (v3) gives up to 5 alternatives (`maxPathAlternativeRoutes`), with live
      traffic by default. It also reassesses a given route (`path`): our own route's time with
      traffic.
    - TomTom's traffic index has covered Tel Aviv for years (from floating-car data).
  - **HERE** allows its results under other content, but its terms forbid exposing HERE
    materials to open-source software whose licence forces disclosure. MapAround is GPL-3.0, so
    HERE is out unless HERE says otherwise.
  - **Mapbox and Google** tie their routes to their own maps (Mapbox's terms as of 2018; Google
    always). Out.
- **An API key can't be hidden in an open-source app.** A small proxy keeps the key, sets limits
  per device and for the month, and hides the user's address from TomTom. Nothing of ours runs a
  server for this yet. The web app's `webTiles` is a browser worker; maparound-server is the
  party server.

## Decisions to make

1. **TomTom for traffic?** Recommended. Before building, ask TomTom to confirm in writing:
   - their traffic (flow tiles, route times) may be shown on our OpenStreetMap maps, in a GPL
     app;
   - a proxy may share cached traffic tiles among users.
   
   One test call at rush hour on the Ayalon checks Israel's live coverage.
2. **Where the proxy runs:**
   - a Cloudflare Worker (free up to 100,000 requests a day, nothing to look after);
   - or an endpoint in maparound-server (already ours, but it's the party server).
   
   Recommended: the Worker.
3. **Default:**
   - Recommended: traffic is off until first used. One line then says what it sends: "Traffic
     sends your route's points to TomTom, through MapAround's server."
   - Settings → Sources → Traffic: MapAround's, your own TomTom key (each user's own free
     20,000), or off. This is like the routing server setting today.
4. **Budget:** what happens past the free 20,000 routes a month.
   - A drive uses about 10 requests (3 at the start, one every 5 minutes), so the allowance is
     about 2,000 drives.
   - After that, either traffic pauses until the month ends or the user pays the overage
     (about $0.75 per 100 drives).
   - Recommended: pause at first, with "Traffic is resting until the 1st" and the own-key option.

## Steps

### 1. Route B (no traffic; all platforms, all profiles, offline too)

- **The router gives alternatives:**
  - `OfflineRouter.route(…, alternative = 1)` sets `rc.alternativeIdx`.
  - Online and on the web, the request sends `alternativeidx=1`.
  - The planner's router and `NavigationSession.router` take the index.
- **Computed after A is shown.** A appears as fast as today; B is computed in the background.
  - Editing the route cancels it (`RoutingEngine.terminate()`). The offline router is
    synchronized, so a new A mustn't wait for an old B.
- **Kept only when worth it:**
  - B shares less than 70% of its length with A;
  - B takes at most 1.5× A's time (hike: its walking time).
  - Otherwise alternative 2 is tried once; otherwise there is no B.
  - The thresholds get tuned on real routes, in Israel and in the Alps.
- **On the map:**
  - B is drawn grey under A, with a bubble at its middle: "+6 min · via Route 6". The road is the
    longest named road on B that isn't on A, from the road names of step 1 of
    NAVIGATION_SEARCH_PLAN.md.
  - Tapping B or its bubble makes it A. The route card shows both lines.
  - Hikes: "via Nahal Amud trail".
- **Android Auto:** the route preview lists A and B, and choosing one highlights it on the car
  map. Check how `CarMapScreen` previews a route now.
- **Saved routes and GPX** save the chosen one.
- **Line mode** has no B.
- **Tests:**
  - the overlap measure;
  - the keep-or-drop rule;
  - the "via" road;
  - an offline B on Liechtenstein's routing data (OfflineRouterTest).

**As built (2026-12-17):**
- **Shared:** `routing/Alternatives.kt`:
  - `shared` (the share of B within 25 m of A, B sampled every 20 m against a grid of A's
    segments), `worth`, `apart` (B's longest stretch away from A), `labelAt` (its middle);
  - `probes` and `via`: up to 5 probes of 40 m along that stretch, read with the road names'
    `/roads` service. The road is the most important kind met (motorway first), then the one
    met most often. Not "the longest": the probes don't measure length.
- **`PlannerSession`:**
  - `State.alternative` (B, its via road, and A's via road for after a swap);
  - `alternativeRouter` (set by Android and the web), `useAlternative()`, `stopAlternative()`.
  - B is looked for after A is set, in a job of its own. `busy` is A's only, so the car's "go
    when routed" doesn't wait.
  - Alternative 2 is tried only when A took under 4 s (on the device it costs three routes).
  - `NavigationSession.start` stops it. Navigation itself doesn't use B, so its router takes no
    index.
- **Android:**
  - `OfflineRouter.route(…, alternative, stop)`: `OfflineRouter.Stop` calls
    `RoutingEngine.terminate()` from another thread. `RoutePlanner` stops it when the coroutine
    is cancelled, for A too, so a new A never waits for an old route on the lock.
  - Online: `alternativeidx=n`.
- **Web:** the same, and the route is now fetched with `httpGetAsync`; the blocking request froze
  the page.
- **Map:** `MapSurface.setPlannedRoute(…, alternative, label, labelAt)`, layers `route-alt-casing`,
  `tap:route-alt` and `tap:route-alt-label` in MapStyle. `MapListener.onAlternativeTap()` swaps,
  by default. `ui/RouteB.kt` has `drawPlannedRoute` (the phone and the car), `routeBLabel` and
  the card's `RouteBRow`. MapScreen: 8,643 dex code units (was 8,640).
- **Hebrew:** "עוד 3 דק'" / "3 דק' פחות" in words: a + or − sign moves to the number's other
  side in right-to-left text, on the card and on the map.
- **Android Auto:** no preview list. The car map draws B, the status line has its comparison,
  and a "Route B" action takes the satellite toggle's place while planning: NavigationTemplate
  allows 4 actions.
- **iOS:** no router is set there, so no B either.
- **Measured:**
  - Jerusalem → Ariel on E35_N30.rd5 (OfflineRouterTest, `BROUTER_SEGMENTS`): by car, A is
    64.8 km and 76 min (816 ms to find) and B 54.1 km and 94 min (756 ms), sharing 13%.
  - A long route stopped from another thread ended in 158 ms.
  - On the emulator (brouter.de): B via Route 1, "+3 min"; the tap and "Use" swap them.
- **Not checked yet:**
  - the thresholds on more routes (Alps, hikes);
  - trail names for hikes ("via Nahal Amud trail"). `RoadNames` reads every road and path, so a
    path's own name shows. A marked trail's name is its route relation's, which isn't read;
  - Android Auto on a car screen.

### 2. The traffic source (after decisions 1–4)

- **One form for traffic messages in the app**, TraFF's: what (closed, queue, slow at n km/h,
  roadworks), where (points along the road, its number or name), and until when.
  - Every source is turned into it: TomTom, and later open feeds, OpenConditions or a TraFF app
    on the phone (RoadEagle, Qz).
  - The rest of the app knows only these messages.

- **The proxy (a Cloudflare Worker):**
  - `/route`: TomTom Calculate Route with alternatives, or reassessing a given route.
  - `/tiles/{z}/{x}/{y}`: traffic flow tiles, cached for a minute and shared.
  - Each install gets a random id with no account. The proxy limits requests per id per hour,
    and stops when the month's budget is spent.
  - CORS for the web app.
  - Its code goes in this repo (`trafficProxy/`) with its own README.
- **In the app:** a `TrafficSource` in shared code (the proxy, or TomTom directly with the
  user's key), the Sources setting, and the privacy line on first use.

### 3. Traffic on the map

- Layers → Data → **Traffic**: the flow tiles as an overlay, redrawn every minute, on phones and
  tablets alike. It also appears on the web map and the Android Auto map.
- A legend: free / slow / queuing / stopped.

### 4. Traffic on our route

- A and B (BRouter's) are sent for reassessment, then:
  - the arrival time is the time with traffic, plus "+12 min in traffic";
  - jams show on the route line, coloured by how slow;
  - B's label compares times with traffic ("−9 min now").
- Offline, or with traffic off, everything stays as today.

### 5. The faster way with traffic

- With the reassessment, one request asks TomTom for its best routes. When one beats our A and
  B by 3 minutes or more, it becomes B: "Faster with traffic, −9 min".
- **BRouter follows it**, so guidance, road names, lanes (from the maps) and offline rerouting
  stay as they are. A via point goes in the middle of each stretch where it leaves our route:
  - on a plain road at least 50 m from junctions, so a divided road's other side can't be
    picked;
  - BRouter's route must then match TomTom's for 90% of its length;
  - otherwise TomTom's own line is used, with turns from its shape (`Guidance.shapeTurns`) and
    road names from the maps.
- **Fallback, if following fails often:** BRouter with weighted no-go polygons around the jams.
- **Try both on recorded rush-hour routes before building the UI.**

### 5b. Closures from open feeds (no key; where they exist)

- Closures and roadworks from open feeds avoid the closed road: BRouter gets a strict no-go on
  that road; a slow stretch gets a weighted no-go.
  - The sources are those countries' feeds, or an OpenConditions instance.
  - On Android, a TraFF app on the phone (RoadEagle, Qz) can also feed them.
- Not for Israel, which has no feed. It helps in Europe and North America, and needs no key.
- Each feed's licence is checked before it's used.

### 6. While driving (car)

- Every 5 minutes online, except in the last 5 km, the rest of the route is reassessed:
  - the arrival time and the "+n min" stay current (panel, notification, Android Auto);
  - a route that saves 5 minutes and 10% or more is offered: "Faster route found, 7 minutes
    faster". A card or a car alert offers "Take it" and "Stay", and stays if nothing is chosen
    in 15 s.
- The reroute when leaving the route (`NavigationSession.reroute`) asks for traffic when it's on.

## Not now

- **Traffic from MapAround's own drivers** (anonymous speeds through our server). It needs many
  drivers and a careful privacy design. It's a later idea, and the proxy can become its address.
- **Typical traffic by hour of day, offline:** there's no open data for it.
- **Radio traffic (RDS-TMC)** of our own: it needs a tuner. Qz already does it, and the TraFF
  link of step 5b would take its messages.
- **HERE, Mapbox, Google, Waze:** for the reasons above.

## Open questions

- TomTom's written answer (decision 1), and July 2026's prices past the free allowance.
- Whether reassessing a route (`path`) returns its traffic time and its jams, as the docs
  suggest. One test call will tell.
- Whether BRouter's B is different enough on Israel's roads, or alternative 2 is often needed:
  measure in step 1.

## Sources

- BRouter's alternatives and weighted no-gos: our copy in `brouter/`
  - `RoutingEngine.doRouting`;
  - `OsmPath.addAddionalPenalty` (the reference-track cost);
  - `RoutingContext` (`nogoCost`).
- TomTom pricing: https://docs.tomtom.com/pricing
- TomTom Routing API (other suppliers' maps): https://docs.tomtom.com/routing-api/
- TomTom Calculate Route v3: https://docs.tomtom.com/routing-api/documentation/tomtom-orbis-maps/v3/calculate-route
- TomTom Traffic API: https://docs.tomtom.com/traffic-api/documentation/tomtom-maps/product-information/introduction
- TomTom Traffic Index: https://tomtom.com/traffic-index/ranking
- HERE Platform Terms: https://www.here.com/en-gb/terms/here-platform-terms
- Mapbox terms: https://mapbox.com/tos
- OSM wiki, Traffic data: https://wiki.openstreetmap.org/wiki/Traffic_data
- OSM wiki, TMC: https://wiki.openstreetmap.org/wiki/TMC
- TraFF and RoadEagle: https://traffxml.gitlab.io/ , https://traffxml.gitlab.io/app-roadeagle.html
- OpenConditions: https://github.com/OpenConditions/openconditions
- GraphHopper's list of open traffic feeds: https://github.com/graphhopper/open-traffic-collection
- CoMaps' traffic proposal: https://codeberg.org/comaps/comaps/issues/1252
