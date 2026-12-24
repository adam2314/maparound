# Changelog

## 1.2.2 (version code 21)

- **Map names in Hebrew.** In Hebrew the offline maps, their folders, the download notice, the
  Update card, the "No offline map here" region and MapAround's maps on the map are named in
  Hebrew (Hebrew Wikipedia's names, some written for MapAround: Geofabrik's own groupings like
  "צפון-מערב איטליה"), and a folder's maps are listed by their names in the app's language. The
  maps search finds a map by its Hebrew name and its English one.
- **Israel's map is called "Israel"** ("ישראל") wherever a map's name is shown (it was "Israel
  and Palestine", Geofabrik's name).
- The files keep Geofabrik's and mapsforge.org's names, so a downloaded map stays and is updated
  as before, and searching for a map's file name ("Palestine") still finds it.
- **House numbers on the buildings.** While navigating, the numbers of the next few houses ahead
  are written on their buildings, as the map writes them close in (flat and tilted maps; Android,
  iPhone, the web), clear of our marker; the 3D view (Android) writes the four nearest round us on
  their roofs. They're read from the offline maps, so they work offline; with
  no offline map here there are none. Standing still, navigation shows the nearest round us.
- **Israel's cell sites, a data layer** (Layers → Data → Cellular; Android, iPhone, the web):
  - **What:** the active sites in the Ministry of Environmental Protection's register on
    data.gov.il (8,591 now; the register is updated monthly), each coloured by its network:
    Cellcom, Pelephone, or Partner & HOT (their shared PHI network). Close in, each is labelled
    with the newest generation it serves (5G, 4G…).
  - **Tapping a site** shows its type (rooftop mast, small indoor site…), the generations it
    serves, its address and site number, and its operating permit: the date, the radiation
    measured for it as a share of the health limit, and the permit itself (PDF).
  - **The legend** takes a network off the map, and back.
  - It's downloaded when first shown (about 2 MB) and kept for a week. It shows where the
    antennas are, not measured coverage: the Ministry's coverage map (Ookla's measurements) isn't
    published as data.
- **Importing a finer elevation model** (Offline maps → Terrain → Import an elevation model;
  Android for now): one GeoTIFF of heights, with cells of 1 to 100 m, in a projection the raster
  maps already read. It's used first wherever it has heights: contour lines, hill shading (to zoom
  14 instead of 12), the 3D view, line of sight, heights and route profiles; the 30 m tiles take
  over where it has none. For Israel: omap.org.il's 10 m model, from the Survey of Israel's
  contour lines (188 MB), downloaded in the browser and imported; MapAround doesn't download or
  host it. The guide's Elevation page says how.
- **Fixed: searching offline could close the app** (out of memory) in a city, with a map that
  has no search index yet (Israel's current one). It read every name within 25 km, streets'
  and buildings' outlines included, before looking for the ones that match: 60,000 of them round
  Tel Aviv, and again for each word typed, as an earlier search didn't stop. It now reads only
  the names that match, a part of the map at a time, and an earlier search stops at once.
- **Less memory in the background** (Android): when MapAround goes out of sight, also while it
  records, shares or navigates, it gives back what it can make again: the map's tiles that aren't
  on the screen, its kept images and map pieces, the imported elevation model's heights and the
  transit lines read. A phone short of memory then has less reason to stop it. One phone stopped
  it after a long recording with 1.1 GB in use.
- **Fixed: the 3D view kept its memory after it closed** (Android): changing the map while in
  3D could leave an earlier 3D view running unseen, and a closed one's hidden map pictures kept
  their tiles. Every 3D view made is now closed when it's left, with its pictures' tiles. After
  3D and satellite, MapAround in the background went from about 700 MB to 320 MB.
- **The 3D view credits an imported elevation model** too, as the map does.
- **Fixed: the 3D view ignored a map picked in Layers** (Android): satellite imagery, a
  background, a theme or another online map chosen while in 3D now shows there, the view carrying
  on from where it was. It took only what was chosen when it opened.
- **OpenStreetMap France, CyclOSM and Humanitarian are gone** from the online maps: OSM France's
  servers, which draw all three, blocked the app. OpenStreetMap Germany's (the same data, in
  OpenStreetMap's own style) is the default instead and takes their place wherever one was chosen,
  also in a link's `layer=`.
- **On Samsung phones, the "Android stopped MapAround" message names Samsung's own list too**:
  besides setting Battery to Unrestricted in the app's settings, adding MapAround to Never
  sleeping apps (Settings → Battery → Background usage limits).
- **A data view's link opens what was tapped in it again** (the web app's address, `sel=`: a
  forecast, a country, a cell site): since 2026-12-11 it opened the layers without the card.
- **Android Auto's test drive** (its quality guideline NF-7, which Google's review rejected
  MapAround for on 2026-12-23): when Android Auto turns on auto drive (`adb shell dumpsys activity service
  app.maparound/.car.MapAroundCarService AUTO_DRIVE`), navigation started afterwards drives
  itself along the route at the route's pace, a position a second instead of the GPS's: the car's
  map, the maneuver card, the voice and the arrival time follow it. It works without location
  access too, starting from where the map last was. The car says "test drive" in its status line.
  It ends with the car session, and navigation it drove stops then.
- **Android Auto, checked against all of Google's quality guidelines for navigation apps:**
  - **Fixed: the car's Turns list could close MapAround** a few turns after it was opened. It
    dropped each turn passed, and Android Auto counts a list with other rows as a new screen and
    closes the app at the sixth (AC-1). The list now keeps the turns it opened with, each turn
    behind us marked "passed", and only the distances change. It closes when the route changes.
  - **The car shows "Finding the route…"** while a route is calculated, and "No route found" with
    the reason when there's none. Before, the map stayed as it was.
  - **Sent to the phone only when it's safe** (VI-1): "When it's safe, allow location for
    MapAround on your phone", and download maps "on the phone when parked".
  - **Each new instruction pops up on the car** while another app is on its screen (NF-3); the
    card in the car's rail keeps the distance. Before, only the first one did.
  - **"Navigate to" requests are declared on the phone's activity too**, where Android Auto looks
    for a navigation app's support for them (NF-6); the car's session handles them as before.
  - The car's search, position and zoom buttons are tinted by the car (VD-1).
- **Fixed: a place shared from another app (Google Maps) could open MapAround and show
  nothing.** Three ways it went missing:
  - Text sent as styled text, or only in the share's clip, wasn't read.
  - A link with a picture beside it (a place's preview) was taken for a file to import.
  - Every message about something shared vanished at once, so a link that couldn't be opened
    looked ignored.
  Now the pin shows, or a message says why not.
- **Something shared while MapAround has a screen open over the map** shows on the map: Settings,
  Layers, search, the 3D view, a card or a dialog closes for it (Settings stayed over the whole
  screen on a phone, with the map moved under it, out of sight). "Opening the shared link…" goes
  once it's open.
- **Links that only name a place** are opened too: places shared from Google Maps that lead to
  their name and address without a position (`…/maps?q=Café X, Herzl 5, Tel Aviv&ftid=…`), Google
  Maps place pages without one, and geo: addresses (`geo:0,0?q=…`, as calendars and contacts
  send). MapAround looks the name up with its search (online), its address alone if the whole
  isn't found; where OpenStreetMap lacks the house number it can find a namesake (Herzl 1 in
  Zikhron Ya'akov for Herzl 1, Haifa).
- **The watch app targets Android 15** (API 35), which Google Play requires of Wear OS updates
  since 2026-08-31; the phone app already targets Android 16.

## 1.2.1 (version code 20)

- **Route B: another way there**, shown with the planned route when it's worth taking (Android,
  the web, Android Auto), offline too, for every profile but Line:
  - **On the map:** B is drawn grey under the route, labelled with how it compares and the road
    it goes by where it leaves the route: "+3 min · via Route 1". Tapping it makes it the route.
  - **On the route card:** B's length and time, the same comparison, and "Use".
  - **In the car:** B on the car's map, its comparison in the status line, and a "Route B"
    button (in the satellite button's place while planning).
  - **Which:** BRouter's alternative, found after the route is shown, so the route comes as fast
    as before. B is offered only when at most 70% of it runs along the route and it takes at most
    1.5 times as long; otherwise BRouter's second alternative is tried. Editing the route, or
    starting navigation, stops the search at once.
  - Saving or sharing keeps the route chosen.
- **Jeep, a fifth route profile**: a 4×4 that prefers dirt roads (Android, the web, Android
  Auto), offline too:
  - It takes tracks of every grade (4×4-only ones too) and unpaved roads, as far as their access
    tags allow: never footpaths, cycleways or ways closed to motor vehicles. Gates are passed,
    at a small cost (one may be closed); bollards and other barriers aren't.
  - Dirt wins where it isn't much longer than asphalt. Times are honest: 30–50 km/h on good
    tracks, 12–20 km/h on rough ones.
  - Measured on Israel's routing data (car → jeep): Arad → Ein Gedi 0% → 38% dirt; Katzrin →
    Ein Gev 0% → 50%; Beit She'an → Afula 0% → 88%; Dimona → Arad 0% → 80%.
  - Online (on the web, or where no routing data is downloaded), the app uploads its profile to
    brouter.de's profile service once and routes with it there.
  - Guidance, the icon and Android Auto treat it as a car. Android Auto plans by jeep when the
    phone's planner was last set to Jeep.
- **Turns: the route's turns as a list** (Android, the web, Android Auto):
  - On the route card, **Turns** lists every turn with the road it leads onto and the distance
    from the one before. The road names come from the offline maps.
  - While navigating, the list button in the bottom panel shows the turns ahead from the next
    one, with what's left of the trip.
  - In the car, a **Turns** action while navigating (in the satellite button's place) shows them
    on the car's screen.
- **Lanes and exit signs while driving** (Android, the web, Android Auto), from MapAround's maps
  of the next monthly update (older maps have none, and nothing changes):
  - **Lanes:** under the next turn, once it's 2 km away, the lanes before it, left to right as on
    the road, those for the turn bright. On motorways and trunk roads the voice says them too:
    "In 1 km, take exit 21 towards Netanya, use the right two lanes".
  - **Exits:** "Take exit 21 towards Netanya" where the exit has a number and a sign, on the
    screen, in the voice, in the turn list and in the car; "Keep right towards Route 4" where
    it has only the sign's numbers.
  - **In the car:** the lanes on the car's turn card.
- **Offline search of the whole region, with addresses** (Android, iOS), with MapAround's maps
  of the next monthly update:
  - Each map comes with a search index of its region's named places, streets, POIs, trails and
    house numbers. The app fetches it a moment after the map (about 12 MB for Israel; it waits for
    Wi‑Fi when maps do).
  - Offline search then finds anything in the region, not only within 25 km: "Herzl 12 Haifa"
    goes to the house, "Dizengoff Tel Aviv" to that street, in any language the map has.
  - A word one letter off is still found ("Jerusalm"), from five letters on.
  - Searching takes a few milliseconds. Maps without an index (older, imported or mapsforge.org
    maps) are searched within 25 km as before.
  - A place whose name the map keeps only in other languages no longer shows that language's code
    before it ("enPizzeria").
- **Fuel, water, food… near you or along the route** (Android, iOS, the web), from the offline
  maps, any map (streamed ones too):
  - Chips under the search field: fuel, water, food, parking, camping, toilets, viewpoints.
  - **Nearby:** within 2 km, nearest first, looking up to 6 and 20 km when there are fewer than
    12.
  - **Along the route**, while navigating or with a route planned: within 2 km of a car's or a
    jeep's route, 1 km of others, ahead of you, in order along it: "in 12 km · 300 m off the
    route". "Nearby" is still there. A long route is read in pieces, so the first places show at
    once.
  - **Water** is drinking water, water points, springs (not those the map says aren't for
    drinking) and any place that says it has drinking water (a well, toilets: "Toilets · Drinking
    water"). **Food** is restaurants, cafés, fast food, pubs, supermarkets and bakeries.
  - Car parks and camp sites drawn as areas count once, also with a point inside them.
  - Reading Tel Aviv's or a 109 km route's places takes under 0.1 s on a PC.
- **The web app no longer freezes while a route is calculated**: the route is fetched without
  holding the page up.
- **Android Auto follows your position as soon as location is allowed on the phone.** The car
  screen asks for it; allowed while the car screen stayed on, the car went on "Waiting for GPS"
  until MapAround was opened on it again. A place picked meanwhile is now gone to with the first
  fix (a route, and guidance for "navigate to").
- **Guidance on the car starts close in**, at the zoom for seeing the turns, also when it starts
  from a place picked further out; following the car kept the map far out.
- **A place found without a name no longer can close MapAround on the car**: Android Auto refuses
  a list row without a title. Such a place (online search can return one) shows what it is, or
  its coordinates.
- **A location opened from WhatsApp shows its pin.** A link opened from another app's chooser
  started a second MapAround next to the open one, and the pin went to the hidden one: links,
  shares and files now always go to the one MapAround.
- **A dropped pin's short link from Google Maps** is read also when it leads to Google's search
  for the coordinates (`/maps/search/31.18,+34.57`).

## 1.2.0 (version code 19)

- **Public transport, a new data layer** (Layers → Data → Movement), on the web and the phones:
  - **Lines:** trains, metro, light rail, trams and ferries in their own colours, side by side
    where they share tracks, with their numbers along them. Buses from closer in, labelled with
    every number on the street ("5 · 18 · 61").
  - **Stops and stations:** with their names. A station whose two tracks each have a stop shows
    its name once.
  - **Legend:** by mode. A tap hides a mode or puts it back.
  - **Tapping:** a stop shows its name, code and lines; a street shows the lines along it. A
    line's number opens its card (name, directions, operator and network, a link to
    OpenStreetMap), and the map picks the line out with its stops, fades the others and fits its
    route. Closing it goes back to the stop. The details come with each map in a small file of
    its own, fetched when there's a signal (not yet on the web).
  - **A picked line** shows at every zoom (a bus or tram line further out than the tiles draw
    buses), in its colour with its stops, and its card fits the whole line. The card's headline
    has the operator: "Bus 570 · Metropoline".
  - **Where it comes from:** OpenStreetMap's routes, built into MapAround's maps by the map
    pipeline. The maps get them at the next monthly build (mid-January).
  - **Israel's buses** come from the Ministry of Transport's timetable, published every night:
    OpenStreetMap has about 570 of Israel's 3,100 bus lines, the timetable all of them. With the
    layer on over Israel, the app gets the file (3.5 MB) and looks for a newer one every 6 hours.
    Only the routes running today are drawn, and a line's card gives its directions with their
    towns. Trains and light rail still come from the maps. On the web too.
  - **Older maps:** a map from before then has none. With the layer on, it offers the map's
    update as soon as one with public transport is out.
  - **The map's own tiles** don't include public transport, so they don't grow.
- **Drainage basins are a map tool, watersheds a Terrain layer** (Android, the iPhone and the
  web): **Basin** joins Azimuth, Sight, Viewshed and Coords in the map tools. A tap on a stream bed
  works out its basin, and the tool's panel has what the card had: its figures, where the water
  goes, the rain over it, Share. The watersheds are a switch in Layers → Terrain, phones
  included. The phones' Data tab gains **MapAround's maps**: the outlines of the maps there are to
  download. Old web links (`data=basins`, `data=watersheds`) still open them.
- **The app starts seconds sooner with many tracks** (Android): every GPX file in the library was
  read before the first frame; with 20 one-hour tracks that held the start up by 2 s on an
  emulator (1.7 s → 3.7 s), more on a phone. The library is now read in the background, and GPX
  files are read about twice as fast on every platform (their times and numbers were read with
  general-purpose parsers that took most of the time).
- **Offline map tiles from zoom 14 in are made from one read**: each tile read its map block four
  times, once per quarter, and every line and area that crossed quarters went into the tile once
  per quarter: four times over at zoom 16. Tiles are now 35–60% smaller and made faster (Cayman
  Islands, zoom 16: 25 MB → 10 MB over all tiles), so the map draws close views sooner and with
  less memory. Partly see-through areas (forests, parks, scrub, wetlands, orchards) that crossed
  quarters were drawn on themselves up to four times and looked darker close up than further out
  (in Topo, a park's green came out deeper); they now look as the style means at every zoom, and
  lines' and outlines' edges no longer thicken where they doubled. Tiles kept from before are made
  again.
- **A long recording no longer slows the map**: the whole line went to the map again at every
  fix (tens of milliseconds a second on the main thread after a few hours, and MapLibre re-cut it
  all). The line now goes in two parts: all but its last 500 points, sent again every 500 points,
  and the last ones, at every fix. The car screen no longer re-sends the recording for a new
  accuracy alone, nor the whole route at every navigation fix.
- **Navigating on foot draws the map less often**: the glide moved the map 30 times a second by
  a few centimetres, a small part of a pixel; it now moves it once that adds up to a third of a
  pixel (about 5 times a second walking, every frame in a car).
- **The compass in landscape**: the screen's rotation was asked of a context that has no screen,
  which threw at every reading from Android 11 and took the screen as upright: the heading was 90°
  off with the phone on its side (a car mount). It's now asked of the display service.
- **Online maps load faster** (Android): the app's own HTTP client for the map allowed 5 tile
  requests at a time to a server, MapLibre's own allows 20; it now allows 20 too. A tile of the
  offline map that the map no longer wants (it moved on) isn't made any more.
- Less work in the background: the map's looks at where it is (map offers, the grid, terrain,
  trails) wait while the app isn't on screen; network location is asked for every 10 s, not every
  second, as it only counts while GPS is silent; the download lists for streamed maps are tried
  again after 1, 2, 4… up to 30 minutes when they can't be read, not every minute, and not while
  streaming is off; the regions file is read once when several parts of the map ask for it at the
  same time.
- **The map no longer freezes for a second after the app opens**: the first time a style or a set
  of its options was used, its rules (Topo v2: 1,800) were made into the map's layers on the main
  thread, twice. That's now done in the background, with the map's files. And with marked trails
  on and maps that have them built in, the online trails overlay no longer goes on at the start
  (a whole new style, online tiles asked for) only to come off a moment later.
- **The map screen no longer redraws itself at every location fix**: the whole screen (its
  buttons, cards and panels) was laid out again each second, more in a car, and 25 times a
  second while a party member's history was replayed. Now only what shows the location, the
  speed, the recording or the replay is redrawn. On an emulator: 40 fixes redrew the screen 61
  times before, none now, also while recording or navigating.
- **The first starts after an install or update are about 10% faster** (Android): the app now
  comes with a baseline profile, the code a start and the main screens run, which Google Play
  compiles ahead of time on install (1.36 s → 1.22 s to the first frame on an emulator).
- **Faster map styles and offline tiles**: a style's symbols are drawn once and kept, not made
  again from their SVGs at every style change (Android); offline map tiles are made with about a
  third less memory churn, and the map's tile workers share one sea mask instead of working it
  out up to four times.
- **Less background work:**
  - **The watch:** the phone sends the watch its state only while a watch with MapAround is
    connected, not every second to no one. A watch with an older MapAround gets nothing until its
    app updates.
  - **A Meshtastic radio out of reach:** after 3 tries the phone waits for it with Android's
    low-power connect, instead of scanning hard every minute for as long as the party is on; with
    Bluetooth off, it waits for Bluetooth to come on.
  - A party asks for network location every 10 s at most; a finished map download and the 3D
    view's map pictures are handled off the main thread; a long recording no longer copies all
    its points at each fix.
- **Search results keep their place** while typing: rows are kept, not drawn again, when the
  results are re-ranked.
- **A report after the app closed unexpectedly** (Android): at the next start the app says what
  happened and offers to send the developer a report, by the user's own email app (shown before it
  goes; nothing is sent otherwise). It has the app's and Android's versions, the phone model, how
  the app ended and, after an error, its trace. A crash's trace is kept as it happens; from Android
  11, Android's record of how the app ended adds freezes (the main thread's trace), crashes in
  native code (the map engine), and Android stopping the app while it was sharing, recording,
  navigating or downloading (with what it was doing, and a pointer to the app's battery settings).
  Google Play's reports only come from phones that share diagnostics with Google, and don't show
  the app being stopped. The privacy policy has a section on it.
- **Recording with only approximate location allowed no longer closes the app**: Record started
  the recording service, which stopped again (a track needs precise location) before going into
  the foreground, and Android closes an app for that ("did not then call startForeground"). The
  service now goes into the foreground first, and Record asks Android to make the location precise
  (Android's "Change to precise location?").
- **A height of "NaN" no longer closes the app**: a GPX file with `<ele>NaN</ele>` (what some
  apps write for no height), or a map's peak tagged `ele=NaN`, gave a height that couldn't be
  rounded for the elevation profile, a place's card, a peak's card or a track link. Such a height
  is now read as none, also in places and tracks already saved with it.
- **Links with a broken `%` escape no longer close the app**: a track link cut off inside its name
  ("…&n=Wadi%2"), a `?gpx=` link or a GPX file name with a bad escape, shared to MapAround, typed
  in search or the coordinates field, threw on decoding. The name (or the link) is now just left
  out; a catalog listing skips such a row.
- **Navigation started on the car without location access no longer can close the app**: the
  navigation service isn't started without it (as the party's isn't), since a location service
  that can't go into the foreground makes Android close the app.
- **The legend no longer can crash with an imported map style** that draws forest and wood
  differently: their two "Forest" rows had the same list key.
- Smaller guards: the Satellites screen's "Open settings" on a phone without that settings page,
  and the line-of-sight graph's labels on a graph narrower than a label.
- **Charts no longer crash the app when squeezed**: a label on the elevation profile, the speed,
  barometer or motion chart that fell outside a chart smaller than usual (a small screen, landscape,
  large text) made Compose throw ("maxHeight(-3) must be >= than minHeight(0)") and closed the
  app. Such a label is now just left out.
- **Leaving the 3D view no longer can close the app**: a last frame handed over after the view
  was gone asked for its names to be placed on a thread already stopped, which threw.
- **The map no longer freezes the app when it changes size** (turning the phone, split screen,
  unfolding, the keyboard): MapLibre held the app until it had drawn the map at the new size, so a
  slow frame made Android report the app as not responding. The map is now drawn in a TextureView,
  which takes the new size with its next frame (the car's and second screen's maps are unchanged).
- **Maps of South Georgia and the South Sandwich Islands, the Kerguelen Islands, and the Amsterdam
  and Saint Paul Islands**: like the Caribbean islands, Geofabrik has them only inside a whole
  continent's extract (South America, Australia and Oceania), so they had no map. The map pipeline
  now cuts them out of it (South Georgia, the South Sandwich Islands from Zavodovski to Southern
  Thule, Shag Rocks and Clerke Rocks; Kerguelen with its outlying islands; Amsterdam and Saint Paul
  as one map); looking there, the map offers them, and the download list has them under South
  America and under Australia and Oceania. The app knows their outlines, so **MapAround's maps** in
  the data layers draws them.
- **Hebrew names no longer show as empty boxes on the web**: the web app's Hebrew letters came
  after the first screen, behind two larger fonts (2.2 MB), and text laid out before they arrived
  kept empty boxes even once they were there: a party's Hebrew name in the invite's question
  ("Join …?") stayed boxes on maparound.app. The Hebrew font (110 KB) now comes with the app's own
  files, before any text, in every language; and text laid out before a later font (Arabic,
  symbols) is laid out again when it arrives.

## 1.1.1 (version code 18)

- **Maps of the Caribbean islands, Bermuda and the Falklands**: there was no offline map of the
  Cayman Islands, Turks and Caicos, the British Virgin Islands, Anguilla, Saint Martin, Saint
  Barthélemy, Saba and Sint Eustatius, Saint Kitts and Nevis, Antigua and Barbuda, Montserrat,
  Dominica, Saint Lucia, Saint Vincent and the Grenadines, Grenada, Barbados, Trinidad and Tobago,
  Aruba, Curaçao and Bonaire. Geofabrik, where the maps' data comes from, has them only inside its
  whole Central America, so neither MapAround's maps nor mapsforge.org's had them, the map stayed
  empty there and offered nothing to download. The map pipeline now cuts each of them out of
  Central America, and also builds Bermuda and the Falklands, whose data was there but left out.
  Looking at one, the map streams it and offers it (**No offline map here** → **Get map**), and
  the download list has it under Central America (Bermuda and the Falklands under the United
  Kingdom). On Android, the iPhone and the web.

## 1.1.0 (version code 17)

- **Search finds places online as you type, in one list**: online results (OpenStreetMap, through
  Photon) now come in a moment after you stop typing, not only on pressing search. The results
  from your places, the offline maps and online are one list, best first:
  - names that match best;
  - among those, your places and towns before villages, peaks and springs, and those before streets
    and shops;
  - then the nearest.

  The same place, or the same street in pieces, shows once. Searching "Jerusalem" from Haifa now
  finds the city first, not only Haifa's Jerusalem Street, and nearby places still come before far
  ones of the same kind. Names come in your language where the server has it (English, German,
  French). With the app in Hebrew, a search written in Hebrew gets the places' own names
  (Hebrew in Israel), which came in English before. On Android, the iPhone and the web; the
  car's search uses the same order.
- **Navigation names the road you turn onto**: "Turn left onto Herzl", on the turn card, in the
  voice, in the notification, on the watch and in Android Auto. The router's routes have no names,
  so they're read from the offline map (or the streamed one) along the route just after each turn:
  the road it runs on, not the pavement beside it, and at a roundabout the road out of it.
  Motorways and trunk roads go by their number ("Route 6"), and a road with no name by its number.
  Names are in the app's language where the map has it. The voice says a name only when it can
  read it (Hebrew letters for the Hebrew voice, Latin ones for English), otherwise just the turn.
  On Android, the iPhone and the web.
- **Navigation glides instead of jumping**: the map and your position moved once a second, a
  second's travel at a time (28 m at 100 km/h), the position first and the map catching up after
  it. Now both are drawn about 30 times a second, carried on at your speed between fixes: along the
  route while you're on it (round its bends, and on the road rather than wandering beside it with
  the GPS), else straight on. A fix that disagrees is caught up with over a moment, not jumped to;
  the turn, zoom and tilt ease the same way, and standing still nothing is drawn again. The
  accuracy circle round the position is left out while navigating. On Android and the web.
- **Your position shows the way you go**: an arrowhead round the blue dot points the way you're
  heading, while navigating and whenever you move at walking pace or faster. On Android, the iPhone
  and the web. Navigating on Android, the dot also shows how you travel: a car, a cyclist or a
  hiker for the route's kind, or your party icon when it's one of that kind (a 4×4 for the car).
- **The web's 3D view zoomed out to the globe no longer stops working**: after a move there, it
  put the view's middle on the ground by a reckoning for a flat map, which from that high up ran
  past the pole, and the map stopped with an error. On the globe the camera is far above any hill,
  so that step (and turning around a place, which goes around the middle there) is left to closer
  in. On the web.

## 1.0.1 (version code 16)

- **Marked trails in Topo's look on older maps too**: an older offline map without the trails
  built in (mapsforge.org's, from before MapAround made its own) left them to waymarkedtrails.org's
  online layer, in its look (purple lines, trail badges), not in the Topo styles' as on the web.
  Looking at one, a card on the map now says **No marked trails in this map**, and its **Update**
  downloads MapAround's map of the region in its place, in one tap (its size on the card; on Wi‑Fi
  only if that's set). On Android, the iPhone and the web.
- **3D buildings stand up in the car and on the web**: a building whose map gave no height in
  metres was drawn flat, almost all of them. Now it stands at its floors (3 m each, the roof's
  too) or at a usual height for its kind (a house 7 m, flats 12 m, an office 14 m), as in the
  phone's 3D view.
- **The phone's 3D view: buildings farther away too**: the part of the view drawn from coarser
  pictures (a zoom out from the nearest) had no buildings, and buildings already loaded were
  dropped and loaded again as the view moved. Now they stand up to 2.5 km away and stay.
- **No more stray road pieces on the offline map**: close in (and in the 3D view, and in the car),
  a road, railway, trail or shore sometimes had a straight copy lying across the map, cut off at
  a tile's edge. The map's long lines reached too far past their tile for MapLibre on the phones,
  which wrapped them round. They're cut short now, and tiles kept from before are made afresh. On
  Android, the iPhone and in the car.
- **The 3D view without seams**: farther out, the 3D view draws the map from coarser pictures, and
  where a finer one met a coarser one the map jumped at a straight line (roads twice as wide past
  it, the grid's lines and numbers changing). Now the map fades into the coarser picture with the
  distance, the same on both sides of every such line, so it runs on, softer farther away. On
  Android.

## 1.0.0 (version code 15: out of beta)

Everything since 0.5.3: what the beta's 0.5.4 to 0.5.6 brought (version codes 10 to 14), and the
first release out of beta on Google Play.

### Line of sight: buildings and trees
- **Line of sight counts what stands on the ground**: the offline map's buildings, woods,
  orchards, scrub and trees along the line, at the height the map gives (a height or a number of
  floors) or a usual one ("about 15 m" for woods). It says what blocks the view ("Blocked 1.0 km
  from A by woods about 15 m high"), and when bare terrain would have let you see B. The building
  you stand on and the trees right around you don't count. **Buildings and trees** in the Sight
  tool turns it off for bare terrain. A radio link counts them in the Fresnel zone too.
- **A more detailed side view**: taller, with height lines and distances along the bottom, the
  buildings and trees drawn on the ground in their colours with a key, and **+ / −** to zoom in to
  about 100 m across (a slider moves along the line). Pointed at, it also tells what stands there
  and how high. On Android, the iPhone and the web.
- **Drag a height in the side view**: A's end (the eye or antenna) and B's end (the target) are
  handles. Drag one up or down and the sight line follows with the height beside it ("A · 12 m"),
  and it's checked again when you let go: the same as typing it in the Eye and Target fields.

### Data layers, in Layers, on phones too
- **The data view is now a tab of Layers: Data**, with no mode to switch on or leave. Its layers
  (the countries' figures, Israel's localities, time zones, the weather, drainage basins…) go on
  and off like the other layers, and the tab shows how many are on. While any is, a legend over the
  map says what it is: its **Data layers** button opens the tab, its ✕ takes them all off. On the
  web the tab keeps the search box and what's on the map as chips. The explorer's drawer, its tab
  on the map's edge, and the Data view button in the side rail are gone.
- **On a phone, the data's legend and cards are in a drawer**, the same as the map tools': its
  handle (tapped or dragged down) folds it to one line with the name or the gist ("Drainage basin
  1.1 km²", "Drainage basins") and its buttons; a new card opens it again. One drawer at a time:
  the tools', the planner's or a replay's takes its place while open. On a tablet or a computer
  they stay cards beside the buttons.
- **Fewer buttons beside a drawer on a phone**: while the map tools, the planner, a replay or the
  data's drawer is open, the zoom, record and 3D buttons go away, and the buttons that don't fit
  above the location button are left out instead of going under it.
- **Android and the iPhone have their first data layer: Land → Drainage basins** (Layers →
  Data). Tap a stream bed to see all the land that drains to it,
  worked out on the phone from the elevation data (30 m at High detail, fetched by itself as
  needed): its area, heights, longest flow path and slope, where the water goes, the rain over it,
  and **Share** as GeoJSON, GPX or KML.
- **Then the weather and the rain** (Layers → Data → Weather), on Android and the iPhone too:
  the **rain radar** (RainViewer, a new picture every 10 minutes) and the **temperature** or the
  **wind now** at points over the view (Open-Meteo), each in its class's colour with its value, the
  wind with an arrow the way it blows.
- **And the weather maps, as on the web** (Layers → Data → Weather): NOAA's forecast for the next
  48 hours, on Android and the iPhone: the **temperature**, **clouds** or **rain and snow** as a
  heat map in smooth colours under the map's labels, and the **wind, moving**: particles drifting
  with it and leaving fading trails, which go with the map as it moves. The legend's slider picks
  the hour. The phone draws them itself from the same pictures as the web app, in the same colours.
- **And the GPS traces' heat map** (Layers → Data → Movement), on the phones too: the public GPS
  tracks people uploaded to OpenStreetMap, over the map; the denser the lines, the more people went
  that way.
- **The forecast anywhere**: with the temperature or the wind on, a tap on a point, or anywhere on
  the map, opens the forecast there: now, hour by hour, and the next 16 days. Zoomed in so far that
  no point is in view (they're a few km apart), the legend says so instead of "Getting the
  weather…" for ever.
- **Settings → Sources lists the data sources this app uses**: on a phone the weather's, the
  weather maps', the radar's and the GPS traces', not the web app's photos, buses or cameras.
- **When terrain can't be downloaded** (Wi‑Fi only on mobile data, no room), the basin's card says
  so, instead of working on with gaps.

### Big screens: the map with a side bar
- **On a tablet, an unfolded foldable or a computer, the tabs are in a rail down the side of the
  map** instead of the bar along the bottom: Library, Party, Offline (and Sensors on Android) and,
  at its foot, Settings. The screen's size decides, the same on Android,
  iPad and the web; a phone, also turned sideways, and a narrow browser window keep the bar.
- **Each opens in a panel at the map's side, and the map stays in view.** A track or place shown
  from Library, a member from Party or a map from Offline goes there on the map with the panel
  still open, and a route planned from Library is planned on the map beside it. Wide enough, the
  panel is beside the map; narrower (a tablet upright, a foldable) it lies over the map's side.
  Each keeps its place while another is open; its ✕, its rail button again, Back or Esc closes it.
  Navigating, the map has the whole screen.

### Navigation on a watch
- **A Wear OS app** (first version, built with the phone app): the next turn with its arrow and
  distance, the instruction, distance left and arrival time, and Stop; or the recording's time,
  distance and climb, with Stop & save; or Record. It follows the phone over Google's watch link, in
  the phone's language (Hebrew right to left). A **tile** (swipe from the watch face) shows the
  next turn or the recording, and while either goes on the app's icon is on the **watch face** with
  the turn, or the recording's ticking time and distance. **Route** shows the route around you
  without a map: its line, turns and stops, and you as an arrow (from the watch's own location),
  north up or the way you go, zoomed with the crown, with the next turn and a scale. Not yet tried
  with a real phone and watch together.
- **Turn alerts on any watch.** While navigating with MapAround in the background, each
  instruction ("In 180 metres, turn left", off the route, arrived) is also a short notification that
  vibrates, so a watch that mirrors the phone's notifications buzzes at each turn: Wear OS, Galaxy
  Watch, Garmin, Suunto, Amazfit and others, with no watch app. Also with the voice off, for quiet
  hikes. Each replaces the one before and goes after a minute; "Turn alerts" can be turned off in
  Android's notification settings for MapAround. (The next-turn notification itself is ongoing,
  and watches don't show those.)

### Settings: one place
- **Settings is a screen of its own**, from the gear at the top of every screen but the map
  (Library, Party, Offline, Sensors). Each page has its back arrow, and the phone's Back goes from a
  page (Language, say) to the Settings list, then out: as a bottom sheet, Back closed the whole of
  Settings on Android.
- **Units & formats.** Distance (km, miles or nautical miles; feet or metres close by), height
  (metres or feet), speed, direction (compass points, degrees, both, or mils), time (24 or 12
  hours) and date order (17 Nov 2026, Nov 17 2026, 2026-11-17), plus coordinates. Quick choices:
  Automatic, Metric, Imperial, Nautical. Automatic follows the device's region and clock; the
  region counts only where the time zone agrees, so an "English (US)" phone in Israel stays metric.
  They apply on the map's cards, the party, the tools, Library, Speed, the satellites screen, the
  scale line (in the chosen unit only), charts, the car screen, and navigation's spoken instructions
  ("In 350 feet").
- **Your formats everywhere.** Each of these now follows Settings → Units & formats:
  - **Coordinates:** in the format chosen alone, on the pin card (it showed decimal degrees or DMS
    besides; tapping it still opens the converter with every format), in What's here, the weather
    card, the meeting point, the satellites screen and the share sheet's **Copy coordinates**.
  - **Directions:** as chosen (compass points, degrees, both or mils) on the pin card ("from you"),
    in the measuring and line-of-sight tools, and in Speed's course; the measuring tool's
    magnetic and back bearings too, with mils besides unless directions are in mils already. The
    compass's big readout is in mils when directions are.
  - **Heights and lengths:** in a locality's altitude and the line-of-sight and radio
    explanations (they were in metres).
  - **Speed:** the pace is per mile or nautical mile when distances are, and "stopped" says its
    speed in your unit.
- **How long the screen stays on**, with the app open and while navigating: the phone's own setting,
  2, 5, 10 or 30 minutes after the last touch, or always on. As before until changed: the phone's
  setting with the app open, always on while navigating. (It never goes off sooner than the phone's
  own setting; the Speed screen keeps it on as before.)
- **Party** in Settings: your name and look (also before joining a party: the next one starts with
  them, and a new party's name field is filled in), the server parties meet on (invites include
  it), the online switch and the radio gateway.
- **Sharing**: a shared point, place, route or track, and the GPX file sent with it, now carries one
  map link: **MapAround's** (it opens the place or the line itself, in the app or in any browser), no
  Google Maps or OpenStreetMap ones. Settings → Sharing chooses another instead: Google Maps (a
  planned route as directions), OpenStreetMap (a planned route on BRouter-Web), or all of them, as
  before. A shared point's coordinates are in the format chosen (Settings → Units & formats), as on
  its pin; opened in MapAround, a point without a name doesn't take them for one.
- **Sources**: every online service the app uses, in one list: the map list, the online map,
  satellite imagery, marked trails (online and to download), elevation, online routing and its
  data, search, Wikipedia and photos, the party's server, and (on the web) the data view's GPS
  traces. Each one uses the default, your own
  address (**Check** sends one request and says how long it took), or is off where the app can do
  without it (online search, routing, Wikipedia and photos, maps over the internet). Your own
  address for the map list, Overpass and search is tried first, then the defaults.
- **Regional defaults.** The online map is now **Automatic** until you pick one: from zoom 8 a
  country's national map where there is one (swisstopo, basemap.at, Kartverket, Plan IGN, USGS
  Topo), OpenStreetMap France elsewhere. In France the satellite background is IGN's aerial photos.
- **The first time, the map opens where you are.** With your location allowed, the map moves to
  it once (zoom 12) instead of showing the whole world; a link, pin or invite you opened wins.
- **Starting faster.** Android reads the lists of maps (MapAround's, and mapsforge.org's few
  hundred folders) at most once a day instead of at every start. The web app asks for its own
  files all at once rather than one after another (a small gain; most of the wait is the app
  itself).

### Navigating a saved route
- **Navigate** in a route's menu in Library (and on its card). A route you planned is calculated
  again along its stops, for its turns. A recorded or imported track is followed as it is: you choose
  on foot, by bike or by car, its sharper bends are announced (GPS jitter smoothed out), and if you
  leave it, the way back goes to its nearest point ahead, by the router, or straight when there's
  none, then on along it. Far from it with no route there, it says how far and picks it up when you
  get there.

### 3D on Android: solid ground
- **The ground keeps its shape while it loads.** A tile's terrain and its map picture now load
  apart: the terrain takes a fraction of a second, the picture longer. Moving to a new area, the
  mountains are there at once in their own shape, wearing a softer picture until the sharp one
  comes. Before, they slumped into coarse blobs (or went flat) and rose again level by level.
- **No more popping.** A sharper picture fades in over the softer one, and a more detailed tile
  grows out of the coarser one's shape, each in about a third of a second. Tile edges stay where
  they are, so neighbours always meet.
- **Places seen before show at once.** The map pictures the 3D view draws are kept on the phone
  (up to 150 MB, by map style, for a month). Reopening the 3D view over the same area, its first
  view was ready in about half a second instead of one and a half.
- **Ground around the view loads too**, after what's in view, so turning shows loaded ground
  sooner.
- **Distant mountains have relief.** Where no elevation has been downloaded (beyond the area
  around you, or before the download is done), the 3D view uses small relief tiles from the 3D
  relief source in Settings → Sources (Terrain Tiles by default, about 100 kB each, kept on the
  phone).
- **A regional map has no holes when you zoom out.** With swisstopo, IGN or another regional map
  (or the automatic one in those countries), tiles that server hasn't got (the whole world, or
  past its border) show OpenStreetMap France (Esri for satellite) instead of staying blank.

### 2D and 3D, on the phone and the car
- **The 3D button says 2D or 3D**, where it goes. While navigating it switches navigation's view
  between tilted, the way ahead up (3D), and flat, north up (2D); otherwise it opens the 3D view, and
  its "2D" brings back the flat map, north up.
- **The map no longer stays tilted after navigation.** Navigation stopped elsewhere (on the car, in
  the notification, from another tab) left the phone's map tilted and turned, and the reset to flat
  could be cut short by the next GPS fix. It now always goes back flat and north up, at once.
- **2D / 3D on the car.** A 2D/3D button with the car's zoom buttons: 3D tilts the car's map with
  the way the car goes up and the car low on the screen (as the phone's navigation view), 2D lays it
  flat, north up. It's the same choice as the phone's while navigating, so both screens agree.

### The coordinate converter
- **Nine more formats**: Geohash, GEOREF, Web Mercator (EPSG:3857), ECEF X Y Z, and the national
  grids of Britain (OS National Grid, "TQ 30080 80820"), Ireland (ITM), Switzerland (LV95, LV03 read
  too), the Netherlands (RD) and France (Lambert 93), besides decimal degrees, degrees and minutes,
  DMS, UTM, MGRS, the Israeli grid, Plus Codes and Maidenhead.
- **Any format in, every format out.** What you type is read as whatever it is ("RD 155000
  463000", "EPSG:2154 …", "2'600'000 / 1'200'000", "NN 166 712"); **Read as** picks the format
  where plain numbers could be several grids, each shown with your point in it to recognise yours.
- **Find a format** by name among the results ("swiss", "utm", "רשת"); a grid of another country
  says it doesn't cover the place.
- **Your location in every format** straight away, before you set a point (else the map's centre).
- **A coordinate grid over the map**, in the format chosen for coordinates: a switch in Layers and a
  button in the converter. Its lines get closer as you zoom in (about 110 dp apart): kilometres for
  UTM, MGRS and the national grids (10 m to 1000 km, labelled in km: "711", "3517"); degrees,
  minutes or seconds for the angle formats ("31.75°", "31°27.5′N", "35°23′30″E"); and for
  Maidenhead, Plus Codes, Geohash and GEOREF their cells, each with its code. A grid of another
  country where it doesn't reach is drawn in degrees.

### The party
- **The party speaks a new language, Link v1** (on Android and the web). A position is 32 bytes
  instead of 54, so more of them fit a LoRa radio's airtime. **It doesn't speak the old one:**
  everyone in a party needs this version (the same invite still works). Not yet tried between real
  phones and radios.
- **Positions go when they say something new.** From your speed and heading the others' phones
  carry your marker on; yours sends a position when that guess is off (by 15 m online, as it
  starts), when you stop or start, when a good fix comes back, and at least every minute (on the
  radio, every 10), with the way you went since the last one. The pace follows a mode chosen by
  itself:
  - **Live**, faster, near another member or the meeting point, in an SOS, or moving while
    charging;
  - **Saver**, slower, on a low battery, after 10 minutes standing still, or with no one heard
    for half an hour;
  - **Normal** otherwise, a step down when the radio's channel is busy.
- **Easier on the battery with the screen off.** The party wakes only when something is due
  instead of every second, takes a GPS fix as often as its mode needs (every 2 s in Live, 5 s
  moving in Normal, 20 s standing still, none while you're hidden and not in an SOS), and pings
  the server only when nothing else has gone to it.
- **Back online, at once.** When the network returns, it reconnects straight away (a growing pause
  only while the server can't be reached) and sends your name, position and SOS. A meeting point
  set while offline reaches the server then, as does one the server lost.
- **An invite can carry several servers**: members connect to all of them, and a phone on two of
  them joins those on either.
- **A party server of your own:** [maparound-server](https://github.com/adam2314/maparound-server),
  which you run yourself. Members' ids only their own phone can use, parties open to anyone with
  the invite or by approval, bans and mutes, and a log of messages handed to whoever connects
  later, all from an admin page. On a party's own server the app sends, for that party, your id
  and a secret it made when you joined; the public servers get neither. Your id shows on the Party
  screen under the server. A server that turns a party away (a ban) says so there, and the
  connection carries on for your other parties. Members only on a LoRa radio count too, through a
  gateway, and a gateway puts only the last 30 minutes of the server's log on the air. Not yet
  tried on a real server.
- **Several parties at once,** up to 4. A row at the top of the Party screen switches between
  them, and **Another party** starts or joins one more (joining no longer leaves the one you're
  in). Each has its own id, its own on/off and its own **Share my location**. Your name and look,
  the radio and the online switch are the same for all, and one connection to a server carries
  every party on it. An SOS goes to every party that's on.
- **The party layers.** Under **Party** in Layers → Overlays, each party has a switch for its
  members, one for their **trails** (where each went in the last 30 minutes, a line in their
  colour up to their marker), and one for its meeting point and marks. Each connection (the
  public servers, a party's own server, the radio) has one too, with how it's doing and how many
  members came through it.
  A member shows at their newest position from a connection that's on: hiding one hides what came
  only through it, and it keeps running. With several parties on the map, each one's markers have
  its colour round them and its name after theirs. The radio's Meshtastic nodes can be hidden too.
  An SOS shows whatever is off.
- **A party's marks on the map:** points as badges with their icon (a saved place's category, a
  flag) or their name alone, lines solid, dashed or dotted, areas and circles filled as they were
  made, in their colour (else the icon's, else the party's). They follow their party's **Meeting
  point and marks** switch and the connections that brought them (always shown if made on this
  phone). Tapping one shows its name, note, length, who changed it last and when, with Route here
  and Share. Making and editing marks comes later.
- **In several parties, each says whose it is:** notifications (an SOS, a message, a new meeting
  point) end with their party's name; the party notification while sharing lists every party on,
  with each one's members; the car screen counts the members of all of them. **Meet here** asks
  which party when more than one is on. Each party's colour shows on its chip on the Party screen,
  and tapping its dot in Layers → Overlays picks another.
- **A new guide, [Parties](https://maparound.app/guide/party)** (English and Hebrew): several
  parties at once, and what each shows on the map.
- On Android, the party reaches the servers over secure WebSockets, as the web app does.
- For now, members' ways so far (History) aren't kept once the app closes.
- **Only a real GPS fix goes on the map.** A position less exact than ±20 m (a phone indoors or
  just started, going by Wi-Fi or cell towers) no longer moves a member's marker or goes in their
  history, so it doesn't jump hundreds of metres. It still shows they're there: the members list
  and their card say "no GPS fix (±45 m) · heard 2 min ago", with their battery, and an SOS still
  comes through. The marker stays at their last good position; one who never had a fix is in the
  list but not on the map.
- **A member's card on the map fits narrow screens**: its buttons (History, Route here, Share) go
  on to a second line instead of off the edge.
- **The party carries on in the car.** When the party was on, MapAround on the Android Auto screen
  now starts it again (sending your position), as opening the app on the phone does. Before, with
  the phone in a pocket for the whole drive, it didn't send. Not yet tried in a car.

### Recording: nothing lost
- **On the storage every half minute.** Each point went into the recording's journal as it came,
  so a killed app kept its track, but the phone held it in memory until it got round to writing it.
  The journal is now forced onto the storage every 30 seconds (also while you stand still), so a
  phone that dies, crashes or restarts loses at most the last half minute. The writing is off the
  screen's thread, so the map doesn't stutter for it.
- **Stop & save keeps the track whatever happens.** It's saved under a temporary name, made sure
  of on the storage and only then given its own, and only then is the journal let go. A phone that
  dies at that moment keeps one or the other, never half a file and no journal. A Stop
  that finds nothing in the app's memory (Android restarted the app) saves from the journal
  instead of throwing it away. If the track can't be written (the storage full), the app says so
  and the journal stays, to be saved as a recovered track when the app next starts; it used to
  crash. Renaming a track is written the same safe way.
- **A point cut short** (the app killed in the middle of writing one) is left out instead of
  spoiling the next one or giving the track a time from 1970.
- **Long recordings stay light.** The distance and climb are added up point by point, instead of
  going over the whole track again at every fix (every second, on a ten-hour hike tens of thousands
  of points).

### The map
- **Topo v2, the new default style**: Topo in the look of Tracestrack Topo, the map on
  openstreetmap.org. Light land, pale green forests, bright blue water, OpenStreetMap's road colours
  with their edges, grey contour lines, near-white buildings, brown peaks, at Tracestrack's sizes:
  each road as wide as Tracestrack's at every zoom, small icons, buildings from zoom 16 and shops,
  cafés and hotels from 17. Its colours and sizes come from Tracestrack's own stylesheet (open,
  CC0). What matters on a hike stays Topo's: dirt roads by how passable they are, paths coloured by
  difficulty, marked trails in their waymark colours, blue bike paths with their bike signs, and
  Topo's options. The maps are drawn in it on Android, iPhone and the web (an embedded map too)
  unless another style was picked; Topo is still in Layers → Map → Style.
- **The graphs say what's under the pointer.** Resting the mouse on a track's or a planned route's
  elevation graph, or on the line-of-sight graph, shows the distance there and the height (a
  recorded track: the time too), with a dot on the line; on a phone, a tap or a sideways slide
  shows it, and it stays after the finger lifts. On the line-of-sight graph it also says whether A
  sees that ground; on a radio link, how much of the Fresnel zone is clear there.
- **The viewshed shows on the web and iPhone.** Its green and red ground was missing there: the
  map asked for its picture where it isn't made. The picture is now made by the shared tile
  service on every platform.
- **The legend follows what's drawn, over satellite imagery too.** With satellite imagery or a
  raster map under the offline map, the map draws only the style's lines, icons and names, and the
  legend now shows just those (no forests, fields, water or buildings), on a ground like the
  imagery's, and says why. With the map's lines off, it says the imagery is alone instead of
  showing the style's legend.
- **Saved routes can be edited.** Library → ⋮ → **Edit route** opens a route saved with its stops
  (planned or drawn in MapAround, or a GPX file with them) in the planner on the map: its stops,
  its way of travel, and its line as saved until a stop or the way changes (then it's calculated
  again). The card says which route it is. **Save** writes over it (the same file, its place in
  the list, still shown), or **Save as new** keeps both. While it's edited, its saved line isn't
  drawn under the planner's.
- **Routes show which way they go.** Small white arrowheads along the planned or navigated route
  and the saved routes and tracks on the map, from zoom 10, and the route's line a little wider
  closer in, so it stands out from the map's own lines.
- **The azimuth tool reads like the compass.** Its bearing is in the compass's units, degrees or
  mils (never compass points like "NE", which a compass can't be followed by), and from the north
  the compass is set to: a **Magnetic | True north** switch under it is the compass's own, so
  setting either sets both. Below: the other north's bearing, mils besides, and the back bearing
  (as from B). **Place B by bearing** starts in the same north and units, and line of sight and
  the folded tools say their bearing the same way.
- **Marked trails drawn once.** Where an area had both a MapAround map (trails built in) and the
  older **Marked trails** download (Android), the Topo styles drew both, from slightly different
  lines, so trails showed twice, side by side, and the download's cliffs and ridges were added
  over the map's own. MapAround's maps have the trails built in, so the download is gone: the ⋮ →
  Marked trails item, the Marked trails section of Offline maps, its server in Settings → Sources,
  and its data on the phone (deleted at start). Other maps (online, the basic mapsforge.org maps,
  imported ones) show the online Waymarked Trails overlay, as before when nothing was downloaded;
  the car screen now uses the maps' own trails too, instead of the overlay.
- **Country borders drawn once.** Zoomed out, where the built-in world is the whole map, its
  borders; from the zoom the downloaded maps take over (8), the maps' own alone. The world's
  (Natural Earth's) are a kilometre or two off, and they used to stay beside the maps' wherever they
  strayed more than 2 km from them, and in the country next door: Israel's borders with Egypt
  and Jordan ran double. Where no map is downloaded, there are no borders when zoomed in.
- **No contour lines or hill shading in the sea.** Elevation data spills land heights a few hundred
  metres past the coast, so contours and shading showed in the water (the Gulf of Eilat off Eilat,
  Taba and Aqaba). The sea of your maps now cuts them as they're drawn, so they end at the coast,
  on Android, iPhone and the web. It used to be cut only as the elevation was downloaded, and only
  by maps already there then; the web app didn't cut it at all.
- **Imported styles get mapsforge's icons** (Android). A style that names mapsforge's own symbols
  (`jar:…`) drew none of them: only the files next to it were looked for.
- **Layers in tabs.** The layers sheet has three: **Map** (offline or online, its style, the
  background), **Terrain** (contour lines, hill shading) and **Overlays** (the party, marked trails,
  saved places, the grid, the data view), each tab with how many of its layers are on. Each layer
  is a row with its picture, what it shows and a switch; one that can't show on the map in use says
  why (contours and shading are drawn on the offline maps).
- **A Party layer.** The party's members, meeting point and radios heard go on and off together
  (Overlays → Party), on the car screen too. A member in an SOS stays on the map either way.
- **Query mode** (the button under the layers): every tap on the map, on a marker too, shows that
  point: its elevation and slope (which way it faces), the local time, first light, sunrise and
  sunset (with their directions), last light, moonrise and moonset, where the moon is and how much
  of it is lit, and the next new moon. Below, everything the map draws there (a road, a building,
  a peak, a country of the data view…), by name and kind; tapping one shows all it says about
  itself. The elevation data comes by itself where it's missing. On a map of pictures (raster
  tiles) there's nothing to list, only the point. Times are in the device's time zone.
- **Coordinate grids no longer freeze the app.** On a tilted map (navigating, or tilted by hand),
  the view reaches toward the horizon, and the grid kept widening its spacing to cover all of it.
  A UTM, MGRS or national grid's numbers that far from its area grew without bound, so the grid
  never finished: the phone heated up, ran out of memory and the app closed. That happened on
  Android, iPhone and the web. Degree grids did the same with the world's copies side by side,
  and the Web Mercator grid over the whole world. Every grid now draws only around the map's
  centre, at its scale's spacing. Projected grids stay where they apply (UTM to within reach of
  its zone). A grid's lines are counted out, so nothing can run on. A test now runs every grid
  over hundreds of views: tilted, zoomed in to 24, the poles, the date line, the world.
- **The grid holds still and is the same in 2D and 3D.**
  - **While you pan:** the spacing follows the zoom alone, and a grid covers more than the
    screen, so small moves keep the same lines. The values are written along the lines, where
    the map keeps them in place, instead of at the screen's edge, where they jumped.
  - **UTM zone borders:** each zone's grid runs to its own border, so crossing one shows both
    instead of a jump. Zoomed out over many zones, the zones and bands themselves ("32T").
  - **3D on Android:** the grid is drawn into the map on the terrain, hiding behind ridges as
    the map does. Turning it on or off, or another format, redraws the 3D view where it is.
- **The scale is a line in the corner again**, as before the zoom slider: in the top corner away
  from the buttons, one round distance above the line, in the distance unit chosen only (km and
  m; miles, and feet close in; nautical miles), with a tick at each end, black on a white halo. The zoom slider keeps a plain thumb. The
  compass (Android's, and the 3D view's) sits under the scale. On Android, iPhone and the web, in
  2D and 3D.
- **No zoom slider:** the button column has + and − alone again, one zoom step each. On Android,
  iPhone and the web, in 2D and 3D.
- **Paper map scales:** a tap on the scale line shows the scale now ("Now about 1:63,000") and
  offers 1:250,000, 1:100,000, 1:50,000 and 1:25,000; the map zooms to the one chosen, measured on
  the screen. Android goes by the screen's own dpi; iPhones and iPads by the model's kind; a browser
  can't tell, so the web app guesses (a computer's screen as CSS's 96 to the inch).

### The web app
- **The data view's explorer is the side panel**, as Library, Party and Offline are, on a big
  screen: its rail button opens it there with its ✕, and opening another tab or Settings takes its
  place, instead of a card of its own beside them. Its data stays on the map when the panel
  closes; "Leave the data view" turns it off. On a phone it's the drawer over the map, as before.
- **The data view starts with nothing on**, instead of the world's population and Israel's
  localities: pick what to show. The legend follows what's on (the countries' when only they are,
  also zoomed in over Israel).
- **The address keeps what's on the map**, so a link or a reload shows the same: the map
  (`layer=`), what's over it (`ov=trails,party…`), the data view's layers (`data=c.population,l.size`)
  and what's tapped in it (`sel=c:RUS`), with where the map looks (`map=`) and the pin as before.
  `data=maps` still opens how MapAround's maps stand.
- **The 3D view turns around the place you right-click.** A right-button drag (or ctrl, shift or
  alt + drag) turns and tilts the camera around the spot it starts on, which stays under the
  pointer, marked with a ring while turning: a peak or a valley can be looked at from every side.
  The tilt stops before the camera would go into a hill; started on the sky, it turns around the
  middle of the view as before.
- **3D: no more walls of streaks.** Tilted steeply with a valley or more in view, the relief could
  turn into vertical stripes (MapLibre's globe turning flat between its zooms 10 and 12). The 3D
  view is now flat from zoom 9 and a globe only further out, where its curve shows.
- **Tooltips**: resting the mouse on an icon button (the map's buttons, zoom, the panels, Library,
  Party, Offline, the tools) says what it does. On phones, a long press shows the same.
- **The data view's explorer.** Its panel opens on a tree of what it can show: World (the five
  country figures), Israel (the eleven ways to colour its localities), Time and Movement, with a
  search box that also finds a layer by what it's about ("clock", "heat map", "שעון"). Picking a
  layer shows its legend; picking the one that's on turns it off, so the countries or the
  localities can be hidden.
- **Time zones** (Time): the world's time zones, coloured by their hours from UTC now and labelled
  ("+2", "−3:30"), the sea's too. Tapping one shows its local time (ticking), its offset, how far
  ahead or behind your clock it is, and when its clocks next change ("Clocks go forward 1 h on
  26 Mar 2027 at 02:00"). Built in (0.3 MB, from timezone-boundary-builder, © OpenStreetMap
  contributors), so it works offline; the clocks come from the browser's own time-zone rules.
- **GPS traces** (Movement): OpenStreetMap's public GPS traces over the map, to see where people
  actually walk, ride and drive. It's in Settings → Sources, where it can be turned off or pointed
  at other tiles.
- **Weather** in the data view: the **rain radar** (RainViewer, the past ten minutes, a new picture
  every ten), and the **temperature** or **wind now** at points over the view (Open-Meteo), in °C or
  °F and your speed unit. Tapping a point shows its forecast: now, the next hours, seven days,
  sunrise and sunset, by the clocks there.
- **A fuller forecast, 16 days ahead** (data view → a weather point, or the map under a weather
  map): every hour as a chart you scroll sideways (the temperature and what it feels like, the wind
  as an arrow with its speed and gusts, red when strong, the rain with its chance), and each of the
  16 days with low and high, what it feels like, the wind and gusts, rain and the UV index. Tapping
  a day takes the hours to it. Times stay right across a change to or from summer time.
- **The data explorer's tab doesn't cover a card any more** on a phone: it sits in the middle of the
  room between the note at the top (no offline maps yet) and the cards at the bottom, and folds away
  while a tall card leaves no room, until it closes.
- **Hebrew: speeds, heights and rain read in order** in the data view's cards ("26 קמ״ש", not
  "קמ״ש 26"; "בגובה 751 מ׳"; "3.1 מ״מ").
- **Countries named on the map**, in the app's language (Hebrew or English): the big ones from far
  out, the small ones as you zoom in. Tapping a country now also shows its **flag**, its **area**
  (km², square miles or square nautical miles, as your distance unit), its **capital** and its
  **official languages**, and a **Wikipedia** link (Hebrew Wikipedia when the app is in Hebrew).
  These come from Wikidata and Wikimedia Commons and are built in, so they work offline.
- **Weather maps** (Weather), like a weather site's:
  - **Wind, moving:** streams of particles follow NOAA's forecast wind across the map.
  - **Temperature**, **clouds** or **rain and snow:** shown as smooth colours, with a legend.
  - **A slider** steps through the next 48 hours, every three, starting at the hour nearest now.
  - **Tapping the map** opens the forecast there.

  The graphics card draws them from NOAA's GFS model (public domain), which MapAround's own
  pipeline turns into pictures every six hours. They're in Settings → Sources, where they can be
  turned off or pointed elsewhere.
- **Street photos** (Look around): Panoramax's open street-level photos, as lines where they were
  taken and dots up close. Tapping one shows the photo (all-round ones can be looked around by
  dragging), its date, author and licence, with **Open in Panoramax** and **Street View here**
  (a link to Google Street View at that spot).
- **Buses now** (Movement, Israel): every bus where it is now, from the Ministry of Transport's
  real-time feed via the Open Bus project, a minute or two behind, with each line's number up close.
  Tapping one shows its line, operator, where it's going, its speed and when it was there.
- **Cameras** (a new branch): **Cameras on the map**, the speed cameras, security cameras and
  webcams OpenStreetMap's volunteers have mapped (red, purple, blue; a speed camera's limit up
  close), from zoom 10. Tapping one shows its limit, which way it faces, what it watches and who
  runs it, with its webcam's page and its OpenStreetMap page. When OpenStreetMap's servers are busy
  it says so and tries again by itself. **Live webcams** (Windy) is there as coming soon.
- **The explorer has a drawer of its own**, opening when the data view is switched on (and from
  the panel's **Data layers**): a search box, what's on the map as chips (tap one to take it off,
  or **Clear all**), and the tree, each layer with where its data comes from; round buttons for
  one-of-a-kind layers, check boxes for those that go over the others. On a phone it covers the
  map until **Show the map**; on a wider screen it stays open beside the map. The panel over the
  map now shows only the legends and notes of what's on.
- The new sources are in Settings → Sources (the radar can be turned off; the weather, photos and buses can
  also be pointed at another server).
- **MapAround's maps** (a new branch, MapAround): every region coloured by how its offline map
  stands: green, built in the latest monthly run; orange, an older map; red, none yet (too big for
  the free build machines, or its build failed). A country whose regions are maps of their own
  (France, the United States' states) is shown through them. Tapping a region shows the day its map
  was built and its size, and how its country stands as one map, with a way to help fund a bigger
  build machine. `data=maps` in the address opens the map with it, as the **support page** now
  embeds it, in English and Hebrew.
- The data view's credits name the countries' and Israel's sources only while those are shown.
- **The explorer's drawer folds away** with the arrow at its top, and the data stays on the map; a
  tab on the map's edge brings it back, also while a country's card is open. (Its ✕ looked like
  leaving the data view, which is at the bottom.)
- **The tapped country is highlighted** while its card is open: outlined in white and a little
  lighter than the others.
- **Cards keep a readable width on a big screen.** A country's, a region's, the weather's and the
  others, a place's or a member's, and the offer of offline maps no longer stretch across a wide
  window: they're at most about the width of a small tablet, at the bottom corner (the offer at
  the top). Phones look the same.
- **Online vector maps** (Layers → Online): OpenFreeMap's **Liberty** and **Positron** (light grey,
  quiet under routes and the data view), drawn in the browser from OpenStreetMap data updated every
  week: sharp at every zoom, the names in the app's language (in Hebrew the Hebrew name, else the
  English one, so a village with no Hebrew name isn't in Arabic), with
  MapAround's routes, trails, party and data view over them. Free, with no account or key. If
  OpenFreeMap can't be reached, OSM France's map shows instead. `layer=ofm_liberty` or
  `layer=ofm_positron` for an embedded map; the support page's map of the builds is on Positron.

## 0.5.3 (beta, version code 9)

### Navigation and screens
- **Starting navigation no longer crashes the app** after Android Auto has been connected. The
  app told the car screen that navigation started; when the car was gone (or not ready) that
  failed and took the app down, on the phone and on the car. Navigation now goes on on the phone,
  and the car is told again a little later.
- **The map on another screen.** With a monitor or TV connected (USB-C or HDMI) or a wireless
  display, **Map layers** offers **Map on another screen**: the full map there, following you and
  closer while navigating, with the same route, tracks and party; the phone keeps its own screen.
  The switch only shows while such a screen is connected.
- **Back does what you'd expect.** On Library, Party, Offline or Sensors it goes to the map; on
  the map it first closes what's open (a place's card, the route planner, the tools, the data
  view), and only then leaves the app. The app uses Android's own back (as Android 16 requires),
  so the back gesture's preview works too.

### 3D on the web
- **Opening the 3D view waits for the relief, then moves in one smooth go.** The map stays as it
  is ("Loading the relief…") while the relief and the tilted view's tiles load, the camera's place
  above the ground worked out first; then a single eased tilt into 3D, with nothing popping in or
  jumping after it. Without a network it goes ahead after a few seconds.

### Android Auto
- **Navigating from the phone shows on the car.** When navigation starts and Android Auto shows
  another app (or MapAround hasn't been opened on the car yet), the next turn appears on the car
  screen as a card (once as a pop-up), kept up to date. A tap opens MapAround on the car screen in
  navigation: the map, the maneuver card and the arrival time. (Android Auto doesn't let an app
  take over the car screen by itself; the card gets you there in one tap.)

### 3D on Android
- **Opening the 3D view waits for what it shows, then tilts in one go**, as on the web. The 2D map
  stays (with "Loading the relief…") while the relief's elevation data comes, if it's missing, and
  the tiles, buildings and names of the view load; the view then appears straight down, as the map
  was, everything already on it, and turns into 3D in one eased move. No more tiles fading in or the
  view starting again when the relief arrives halfway. Without a connection it goes ahead after a
  few seconds.

### The map online, as nice as offline
- **Where no map is downloaded, the map reads it over the internet** (Android), in the same style:
  MapAround's own map where there is one, with the marked trails, path grades and 4×4 tracks, else
  the basic one from mapsforge.org. Only the parts on screen are read (a town and the country around
  it: a few megabytes), and kept for a while, up to 512 MB. The banner says **shown online**, and
  **Get map** still downloads it for when there's no signal. Without a signal what was seen still
  shows, and the rest fills in by itself when the signal is back. A switch in **Map layers**
  (**Online where none is downloaded**) turns it off. Also on the car screen, the second screen and
  in 3D.

### GeoTIFF maps
- **GeoTIFF scans and orthophotos as raster maps** (Android), added like the other raster maps and
  read where they are. Placed by the coordinate system in the file: latitude/longitude, UTM on
  WGS 84 and the other usual datums, Web Mercator, the Israeli grid, Gauss-Krüger, the Greek,
  British, Irish, Nordic, Polish, Croatian, Slovenian and New Zealand grids, Lambert-93, Belgian
  Lambert, or a Transverse Mercator / Lambert / Mercator projection the file describes. LZW,
  Deflate, PackBits, JPEG or WebP, tiled or in strips, BigTIFF too; transparent where the file has
  no data. A big one without reduced copies of its own gets them made once (with its progress), so
  it's quick zoomed out.
- **ECW** can't be opened (its decoder isn't open source); picking one says how to turn it into a
  GeoTIFF with QGIS or GDAL.
- **All raster maps draw better**: thin lines (contours, grids) no longer break up zoomed out,
  slanted lines no longer step, and edges fade out instead of a dark fringe. After an update their
  tiles are made again rather than kept from before.

### Tracks as links
- **Share a track or route as a link.** Sharing from Library now adds a link with the line in it
  (…/maparound/app/#track=…): whoever gets it sees the track in the web app with nothing to
  install, or in MapAround when they share the link to it. Long tracks are thinned to 500 points
  with their shape kept; heights go along, so the climb and the elevation profile come too. The
  line is after the `#`, so it never reaches the website. Opened again, the same link doesn't save
  the track twice.
- **Open GPX files from the web.** A link to a .gpx file shared to MapAround is downloaded and
  imported, waypoints and all. The web app opens them too, as …/maparound/app/?gpx=<link>, when
  the website holding the file allows it (GitHub's raw files do).
- The message after importing a shared track or places now shows; it was cut off before.

### MapAround's own address: maparound.app
- **The website, the web app and invites moved to maparound.app**: the web app is
  maparound.app/app, invites maparound.app/party, the guides maparound.app/guide. Links shared
  before (adam2314.github.io/maparound/…) lead there, and the app still opens old invites and links
  (in Android too). Shared points, tracks, embed codes and guide links use the new address.

### The map in other websites
- **Put the map on any web page** with an iframe of the web app's address plus `?embed`: just the
  map, with its layers and the 3D view, and **Open in MapAround** to go on in the full web app. It
  shows a place (`#map=`), a pin (`mlat`/`mlon`), a track from a link or a GPX file on a website
  that allows it (`gpx=`), with `layer=`, `trails=0` and `lang=` to choose the map, leave out the
  marked trails and set the language. It reads and saves nothing of the visitor's and doesn't ask for their location.
- **Embed in a website** in a track's menu in Library copies the code, the line inside it, ready to
  paste into a page.
- A guide: [The map in your website](https://maparound.app/guide/embed).

### The party
- **More about each member**: their speed and the way they're heading, height, how exact the
  position is and battery, and the time it was taken next to how long ago, in the members list and
  on their card on the map. Speeds in the unit chosen in Settings.
- **Messages in the order they were written**, each with its time. One that comes late (by radio,
  or kept by the server) goes before the newer ones instead of at the bottom.
- **A member's history, replayed.** **History** in the members list (and on their card on the map)
  shows their way so far on the map in their colour and plays it: their marker goes along it with
  the time, the distance so far, speed, height and battery then. Pause, drag to any moment, play
  from the start, ×10 to ×1200 (long stops are skipped). It's what your device received since you
  joined, positions that came late in their place; kept between runs, deleted when you leave the
  party.

### Map tools
- **Pick a point by tapping it, move it by dragging it.** Tapping A or B on the map picks it (a
  yellow ring shows which; further taps on the map move it), and pressing on a point and dragging
  moves it at once, with the result following (Android and the web; a long press then drag
  everywhere).
- **The panels over the map fold away.** The tools, the route planner and a replayed history have a
  handle: tap it or drag it down and only one line stays (the result, the route's length and time,
  the moment replayed, with their main buttons), so the map shows; tap or drag up for the rest.
- On the web, dragging a route stop after a long press works again (the moves weren't reaching it).

### Supporting MapAround
- **A page on what donations pay for** ([Support MapAround](https://maparound.app/support),
  in English and Hebrew). MapAround stays free; donations go to a better web experience (the maps
  hosted where the browser may read them, a domain) and to building the offline maps (the biggest
  countries), and the app stores, with their costs, through GitHub Sponsors; and other ways to help
  (testing, OpenStreetMap, translating). Linked from Settings, from maps that need funding in Offline maps,
  from the website, and as the repository's Sponsor button.
- **The Android beta on the website**: the front page's Google Play button and the party invite
  page lead to a page on joining the beta (the testers' group, then Google Play), in English and
  Hebrew; an invite opened without the app goes there too.

### The Topo style
- **Bike paths you can see.** Bike paths, and the many paths shared by walkers and bikes (in
  parks like HaYarkon), are blue with a white dashed line down the middle, like a painted lane,
  and drawn over the streets they run beside (in Tel Aviv they were hidden under them). Bike
  trails out in the open (singletracks) keep their difficulty colours with a blue line along them.
- **Path colours on the map itself.** The difficulty colours of paths only showed in the legend:
  the map read them from the wrong data. They're on the map now.
- **4×4 dirt roads as a double line** too, its edges dash-dot, after any vehicle (solid edges)
  and high vehicles (dashed).
- **Dirt roads are a double line from zoom 12** (one zoom level further out than before), and the
  marked trails on them colour their edges there too, instead of waymark dots.
- **Dirt roads are just their two edges**, with the ground showing between them: no white band
  down the middle any more (any vehicle, high vehicles, 4×4). **Paths** lose their white casing
  too: just the line in its difficulty colour.
- **Marked trails on dirt roads colour the road's edges.** No more waymark dots down the middle
  of a marked jeep road: its two edges take the trail's colour, still solid, dashed or dash-dot
  for how passable it is. Two colours: one on each edge; a third and a fourth: a second line
  outside the edges. On paths and roads the dots stay. Trail data downloaded before is fetched
  again by itself a little after the app starts (over Wi‑Fi if that's set), since it didn't know
  which roads the trails run on; until then the trails draw as before. MapAround's own maps get
  it when they're next built.
- **A bike sign along bike paths and bike trails**, every so often, from zoom 15. With it, the
  icons the style always had along lines show too: one-way arrows on streets from zoom 16, and
  cable cars, gondolas and chair lifts.
- **Cliffs you notice**: a thicker line and bigger teeth (on the side it drops to), bigger still
  from zoom 15.
- The map draws a trail's colours as one layer each, not one per colour: the many trail lines
  cost the map less.
- **Everything bigger.** Names and icons are 2 points bigger, and lines half as wide again (a
  path's white edge 4.4 → 6.6, a dirt road 6 → 9, a trail's dots 3.8 → 5.7), their spacing
  and dashes with them, so double lines and trails side by side keep their shape. The legend's
  names are 2 points bigger too, with bigger samples.

## 0.5.2

### 3D
- **The 3D view keeps the map's buttons.** The same column as on the map, in the same places:
  search (the view goes to what you pick), layers, route (greyed out in 3D), and the 3D button,
  lit while in 3D, which switches back; the tools button becomes the relief's (relief, buildings,
  satellite imagery), and the zoom slider shows the scale at the view's middle. A compass appears
  on the other side while the view is turned; a tap faces north. The 3D view credits what it
  shows, as the map does: the map's sources, the imagery when it's on, and the relief data.
- **A steadier 3D view.** Panning over ridges and gullies no longer bobs the view: on Android the
  point the camera turns around follows the ground averaged around it, eased; in the web app the
  view's height holds while you move and the middle is grounded with the camera still, also as
  finer elevation arrives (no more drifting after a stop). Gestures are applied once per frame, a
  pinch no longer wobbles the view round (a twist turns it once it's meant), tilting keeps every
  bit of the move, the zoom slider eases and no longer sinks the view, names keep up with the
  ground, tiles reach the screen a few at a time instead of in one long frame, a tile near the
  edge of a finer level no longer flips back and forth, and new elevation data rebuilds the
  Android view once a download is over instead of after every tile.

### The Topo style
- **Dirt roads by how passable they are, paths by difficulty.** Dirt roads show whether any car,
  a high vehicle or only a 4×4 gets through, or none (from the map's smoothness and track grade);
  paths are coloured by difficulty: easy green, medium blue, hard black, very hard red with ticks,
  paved green, sand orange, hard to see dotted. Marked trails are drawn as their waymarks, colour
  and white, so the path's own line shows through. Main roads are red, secondary green, regional
  brown; seasonal streams are dashed. The legend shows it all.

### Offline maps and sources
- **The legend and what the maps contain, on the website.** The Topo style's full legend, each
  feature with its OpenStreetMap tags, the zoom it shows from and its colours and widths, and every
  tag MapAround's maps keep and from which zoom (English and Hebrew). Layers → Legend links there.
  Made from the style and the pipeline's tag list by `tools/map-docs`, so they stay in step.
- **One import for every map file.** **Import a map file** in Offline maps takes a vector map
  (.map, e.g. one downloaded from the web app: it's recognised as that MapAround map, updates and
  all) and, on Android, a raster map (.rmap, .mbtiles, .sqlitedb) alike.
- **Every section explains itself.** Maps on the device, raster maps, terrain, offline routing,
  marked trails, the map downloads and the party's server each say what they are, with a link to
  where the data comes from and to a new **guide** on the website (English and Hebrew).
- **Your own elevation source.** Terrain → Source → Change takes another address for the 1°
  elevation tiles (contours, hill shading, line of sight, the viewshed, the 3D view), and in the
  web app for the 3D view's tiles (Terrarium or Mapbox Terrain-RGB). The map's credits name it.
- **Your own party server.** Party → Connections → Server → Change moves the party to your own
  MQTT server (a wss:// address, for phones and browsers alike). The invite link and QR code carry
  it, so everyone who joins meets there; new parties start on it. Everything stays end-to-end
  encrypted.

### Navigation
- **Navigation looks ahead.** While navigating the map tilts, turns so the way ahead is up, and
  puts you low on the screen, so most of it shows what's coming. The faster you go, the further
  out it zooms: close in on foot, a few streets ahead on a bike, well down the road in a car. A
  round badge shows your speed, in the unit chosen on the Speed screen. The tab bar steps aside
  while navigating so the map has the whole screen; Stop brings it back with the flat, north-up
  map. Drag the map to look around; the location button goes back to the navigation view. On
  Android and in the web app (the iPhone keeps the flat map that follows you for now).

## 0.5.1

0.5.0 went to Google Play's testing track only; 0.5.1 has all of the below.

### Languages
- **MapAround in Hebrew (עברית)**, right to left: every screen, message, notification, unit and
  date, the turn instructions and the voice prompts (with a Hebrew voice on the phone), place
  types, Android Auto, and the web app. It follows the phone's language, or choose it in
  **Settings** (the gear in the Library): the phone's language, English or עברית. Wikipedia and
  place names follow it too.

### Maps
- **MapAround's own offline maps.** The download list is now MapAround's build of OpenStreetMap,
  updated every month, with marked hiking trails, cliffs and ridges, path difficulty (SAC scale),
  trail visibility, surfaces, 4×4-only tracks, fords, glaciers, huts and water points built in.
  The Marked trails download isn't needed for these maps. Maps from mapsforge.org you already have
  are offered as updates. The biggest whole countries (France, Germany, Italy, Great Britain,
  Japan…) need funding to be built; their regions can be downloaded. See
  [my-pipeline](https://github.com/adam2314/my-pipeline).
- **The mapsforge.org maps are still there in the transition.** Regions MapAround hasn't built yet,
  and the biggest whole countries, can be downloaded from mapsforge.org as basic maps (without the
  marked trails); the switch "Basic maps from mapsforge.org" shows their whole list.
- **Terrain when it's needed.** Line of sight, the viewshed and the 3D view now download the
  elevation data their area is missing by themselves (a few tiles, not on mobile data with Wi‑Fi
  only on), show the progress, and carry on when it's in; no more trip to Offline maps first.
  So does the map for its contour lines and hill shading, where your offline maps are, once you
  zoom in (from zoom 10).
- **Smooth 3D.** The 3D view tilts in from the map as it opens and eases back to a flat, north-up map
  as it closes; the map then shows where you were looking in 3D.
- **A zoom slider with the scale.** The map's button column has + and −, and between them a
  slider: drag it to zoom, tap it to jump there. Its thumb shows the scale now, a round distance
  in metres or kilometres above and in feet or miles below, each with a bar as long as it is on the
  map. It replaces the scale bar in the map's corner. On Android, iPhone and the web.
- **Buildings on slopes in 3D.** A building on a hillside sank into the slope on its uphill side.
  Now its roof is its height above the highest corner and its walls go down into the ground below
  the lowest, following the relief as you raise it. On Android and in the web app.
- **A better 3D view, on the whole globe.** Zoom out and the Earth hangs in space with its
  glowing atmosphere; zoom in down to a hiking path. The map on the terrain is drawn like the 2D
  map, names stand up over the mountains (peaks with their heights, villages, huts; hidden
  behind ridges), there's a sky with haze toward the horizon, new ground fades in, and a flick
  keeps the map gliding.
- **The map is drawn on the GPU (MapLibre), on the phone and in Android Auto.** Smooth zooming
  and turning, crisp labels at every zoom, and a compass when the map is turned. The offline maps,
  styles, terrain, trails, raster maps and backgrounds are the same as before; the app makes the
  map's tiles from them on the phone. Turn the map with two fingers.
- **A world map built in (Android).** Zoomed out, and around the countries you've downloaded,
  the offline map now shows coastlines, lakes, big rivers, country borders and the names of
  countries, seas, cities and towns (from Natural Earth), even with nothing downloaded. Before,
  it was blank beyond your maps. Downloaded maps keep their own, exact data. The 3 MB World
  overview download isn't needed any more; you can delete it.
- **No offline map here? The map says which one to get.** Looking at a place none of your maps
  covers, the map names the region whose map is made for it (a state of a big country, else the
  country: "Bayern, Germany"), and *Get map* opens the download list right there. On Android
  and the web.
- **A legend for every map.** Layers → Legend: for the offline styles, made from the style itself
  (roads, track grades, paths, marked trails, water, land, terrain, symbols, exactly as drawn,
  with the style options that are on); for the online maps, their makers' legend.
- **Borders around your maps.** From zoom 8, the world's borders, rivers and town names were cut
  out of each downloaded map's whole rectangle, though the map only covers its region: a
  neighbour's border inside the rectangle (the Rhine north of Liechtenstein) was missing. Now only
  the region is cut (its outline, from the download list's regions).
- **A member's battery in words** ("battery 80%") in the party list: the browser had no battery
  sign to show.
- **Borders in Israel and Palestine, and maps like it.** From zoom 8 their borders were gone: the
  world's were left out for the map to draw its own, but the map's border lines don't say they're
  countries' (OpenStreetMap keeps that on the border's relation). Now the world's borders stay
  wherever a map has none of its own, the West Bank's and Gaza's dashed, up to zoom 12 (closer in
  they're too coarse to show). MapAround's maps from the next build carry their borders themselves.
- **Place icons on Android.** The style's icons (huts, springs, viewpoints…) are SVGs with a size
  but no view box; drawn small they showed only their top-left corner. They're whole now.
- **Country borders at every zoom.** In Topo, disputed borders and lines of control are drawn
  with short dashes.
- **Tap a place on the map.** Peaks, springs, huts, viewpoints, villages and the other places the
  map labels can be tapped: the pin shows what it is (Peak · 2085 m, Alpine hut, Drinking water…)
  with its name in your language and the local one, ready to route to, share or save.
- **What's here?** From any pin: the places the map shows around it, nearest first (offline; tap
  one to go there), and Wikipedia articles about places nearby, in your language and in English
  (online). On Android, iPhone and the web.
- **Wikipedia from the map.** MapAround's maps now keep each place's Wikipedia and Wikidata links
  (from the November build on): a tapped peak, castle, lake or village with an article gets a
  *Wikipedia* button that opens it in your language when there is one.
- **Pictures of places.** A tapped place with an article shows its picture on the pin, and
  *What's here?* shows the photos taken around the point (from Wikimedia Commons), and the
  nearby articles with their pictures. Tap a photo to see it big, with who took it, its licence
  and *Where it was taken* on the map. Online; on Android, iPhone and the web.
- **Hebrew names in offline search on Android.** A phone set to Hebrew (or Indonesian) now gets
  the map's names in its language where the map has them; it got the local names.

### Web app
- **MapAround in the browser** at [adam2314.github.io/maparound/app](https://adam2314.github.io/maparound/app/),
  installable and usable offline: the map (online maps and the built-in world map), search, the
  route planner with online routes, the library (routes and places, GPX import and export), the
  map tools and your position on the map. Terrain and recording come next.
- **The 3D view in the browser.** The cube button shows the map on the relief, as a globe in space
  when zoomed out, with buildings close up and satellite imagery on request; one finger moves,
  pinch zooms, two fingers turn and tilt (with a mouse: the wheel zooms, the right button turns
  and tilts). Esc closes it, and the 2D map then shows where you were looking in 3D.
- **The 3D camera stays above the ground.** Opening 3D close in, in the mountains, could leave the
  camera inside the hill with only sky to see, and so could raising the relief or tilting low on a
  slope. The view now settles onto the ground as the relief arrives, and tilts up where the hill
  behind would be in the way (back to your tilt when it's clear).
- **Line of sight and viewshed in the browser**, with the terrain they need fetched as they go.
- **Contour lines and hill shading on the web's offline maps.** The terrain they're drawn from
  comes by itself as you look closer at your maps, or for a whole map from Offline → ⋮ →
  Contours & hill shading.
- **Hebrew and Arabic names read the right way** on the web map (they came out backwards), offline too.
- **Offline maps in the browser.** Download MapAround's maps (with the marked trails) from the
  Offline tab, then add the file with the file button: the map is kept in the browser's storage
  and drawn offline, like on the phone. A `.map` file you already have can be added the same way.
- **The address follows the map** (`#map=zoom/lat/lon`, as on openstreetmap.org): reload, bookmark
  or share the link and the map opens at the same place and zoom. A pin is in it too, as
  OpenStreetMap's pinpoint (`?mlat=…&mlon=…`), so the link opens with the pin.
- **A data view in the browser.** Layers → *Data view*: the countries coloured by population,
  density, GDP per person, life expectancy or median age (Our World in Data), and, zoomed in on
  Israel, its localities as circles as big as their population, coloured by size, children, young
  adults or people 65 and over, Arab residents, kind of place (city, kibbutz, moshav, community
  settlement…), religion, founding year, altitude, socio-economic cluster or district (the Central
  Bureau of Statistics' and the Population Authority's data, from data.gov.il). Tap a colour in the
  legend to hide those; tap a country or a locality for its figures and an age chart, and *Pin it*
  for What's here and Wikipedia. Downloaded when first used and kept for a week, so it works
  offline too. In Hebrew as well.
- **Join a party in the browser.** An invite link now also offers *Join in your browser*, and the
  web app can start a party too: a full member, sharing your position (the browser's) with the
  group, with SOS, the meeting point, messages and the invite's QR code, through the same
  encrypted relays as the app. Your position goes while the page is open; SOS alerts and messages
  show as notifications while it's in the background.
- **A LoRa radio in the browser.** In Chrome or Edge (Android, Windows, Mac, Linux, Chromebooks),
  the web party pairs with a Meshtastic radio over Bluetooth, as the app does: positions, alerts and
  messages go over the radio too, at the radio's pace, and as a gateway the page relays between the
  radio and online, so off-grid and online members see each other. Other radios' positions show too.
  Not on iPhone (its browsers have no Web Bluetooth) or in Firefox.
- **Shared points open in MapAround's web app.** Sharing a point now also gives a MapAround link
  (OpenStreetMap's pinpoint form, on MapAround's site), next to the Google Maps and OpenStreetMap
  ones: whoever gets it sees the pin in MapAround, in any browser.

### Party
- **Invites are web links** (`https://adam2314.github.io/maparound/party#…`), so messaging apps
  make them tappable and the QR code opens from the phone's camera. The page opens MapAround, or
  Google Play if it isn't installed; the party's code never reaches the website. Older
  `maparound://` invites still work.

### Good to know
- The 3D globe is on Android and in the web app, the built-in world map on Android and in the web
  app; iPhone gets both later.

## 0.1.0 (first Google Play upload)

### Navigation
- **Turn-by-turn navigation.** Plan a route and tap **Start**. You get the next turn and its
  distance, time left, arrival time and voice prompts (which you can mute). If you leave the
  route, a new one is calculated. Navigation keeps going with the screen off.
- **Android Auto.** "Navigate to" a place from the car starts the same guidance on the car screen,
  with the trip on the car's own displays.

### Planning routes
- **Reshape a route by dragging.** Hold a stop and drag it to move it, or hold the route line and
  drag to add a stop there. The route is recalculated when you let go, and Undo takes back the
  whole drag.

### Maps
- **Map styles.** Choose Topo, Classic, Osmarender, Biker or Motorider, or import your own
  mapsforge style (`.xml` or `.zip`). Styles that have options get switches in Layers. In Topo you
  can hide land cover, buildings, boundaries, railways and lifts, names, peaks and springs, or
  points of interest. See [docs/map-styles.md](docs/map-styles.md).
- **Cliffs and ridges** now show on the Topo map. They come with the Marked trails download; tap
  it again for areas you downloaded before.
- **More online maps:** OpenStreetMap Germany, Esri Topo and Street, and national maps for
  Switzerland, Austria, Norway, France and the US. OpenStreetMap France is now the default,
  because the standard OpenStreetMap tile server doesn't allow this app.
- **Your own tile sources** can be exported as a list and imported on another phone.
- **More raster map formats:** MBTiles (from QGIS, GDAL, MOBAC and others) and SQLiteDB (from
  Locus, OsmAnd and RMaps), alongside `.rmap`. Large files are read where they are, not copied.
- **Background downloads.** Terrain and trail downloads keep going when you leave the app or turn
  the screen off, with progress in a notification (Android).

### Party
- **Choose how others see you:** your initial or an icon (walker, hiker, runner, skier, kayaker,
  cyclist, e-bike, motorcycle, car, 4×4, van, truck and more), in any colour. Friends on older
  versions see your initial in the nearest of their colours.

### Map tools
- **Radio link check.** In the line-of-sight tool, switch on **Radio link** and set the antenna
  height at each end and the frequency: a LoRa band, 2.4 GHz, 5.8 GHz, VHF, PMR, or any value.
  The profile then shows the Fresnel zone, the space around the direct line that a radio signal
  needs clear. You get a verdict (clear, partly blocked or blocked) and an estimate of the signal
  loss.

### Good to know
- On iPhone, map styles are limited to Topo and its options, and raster maps and background
  downloads aren't available yet.
- Voice prompts are in English only, and navigation doesn't give street names or lanes.
- Navigation and Android Auto haven't been tried on the road yet; feedback is welcome.
