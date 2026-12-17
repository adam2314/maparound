package app.maparound.i18n

/** The map tools: azimuth & range, line of sight, viewshed, radio links, coordinates, and their messages. */
open class ToolsTexts {
    // ---- the panel and its modes ----
    open val modeAzimuth = "Azimuth"
    open val modeSight = "Sight"
    open val modeViewshed = "Viewshed"
    open val modeCoords = "Coords"
    open val modeBasin = "Basin"
    /** The drainage basin tool before a tap. */
    open val basinHint = "Tap a stream bed to see its drainage basin: all the land whose rain runs to it."
    open val basinTapMap = "Tap a stream bed"
    open val closeTools = "Close map tools"

    // ---- points A and B ----
    /** A point's chip before it's placed: "A: tap map". */
    open fun chipTapMap(name: String) = "$name: tap map"

    /** A placed point's chip with its ground height: "A · 812 m". */
    open fun chipHeight(name: String, height: String) = "$name · $height"
    open fun putAtMyLocation(point: String) = "Put $point at my location"
    open val swapAB = "Swap A and B"
    open val placeBByBearing = "Place B by bearing and distance from A"

    // ---- azimuth & range ----
    open val measureTapA = "Tap the map to place A, the point you measure from."
    open val measureTapB = "Now tap B. Further taps move the picked point (tap A or B to pick it); drag a point to move it."

    /** Under the distance and azimuth: "Magnetic 123° · 2187 mil · back 303°". */
    /** [mils]: null when directions are shown in mils already. */
    /** Under the bearing: the other north's ([trueOther]: true north's), its [mils], and the back bearing. */
    open fun otherNorthMilsBack(trueOther: Boolean, other: String, mils: Int?, back: String) =
        (if (trueOther) "True" else "Magnetic") + " $other" + (if (mils != null) " · $mils mil" else "") + " · back $back"

    /**
     * "Height 120 → 340 m · Δ +220 m · +4.5°", and " · slant 2.8 km" when [slant] isn't null.
     * [delta] and [angle] come signed ("+220", "-4.5").
     */
    open fun heightChange(from: String, to: String, delta: String, angle: String, slant: String?) =
        "Height $from → $to · Δ $delta · $angle°" + (if (slant != null) " · slant $slant" else "")

    /** [magnetic]: the bearing is from magnetic north (as the compass is set); [declination]: signed degrees, without the ° sign. */
    open fun bearingNote(magnetic: Boolean, declination: String) =
        if (magnetic) "From magnetic north, as the compass is set: the true bearing along the great circle less the WMM declination at A ($declination°)."
        else "From true north, as the compass is set, along the great circle; magnetic from the WMM declination at A ($declination°)."

    // ---- place B by bearing and distance ----
    open val placeBTitle = "Place B from A"
    open val degrees = "Degrees"
    open val mils6400 = "Mils (6400)"
    open val bearingMils = "Bearing (mil)"
    open val bearingDegrees = "Bearing (°)"
    open val magneticBearing = "Magnetic bearing (compass)"
    open val distanceField = "Distance (m, or e.g. 2.5 km)"
    open val placeB = "Place B"

    // ---- line of sight ----
    open val radioLink = "Radio link"
    open val radioLinkDetail = "Antennas at A and B, Fresnel zone and path loss"
    open val antennaA = "Antenna at A (m)"
    open val antennaB = "Antenna at B (m)"
    open val eyeA = "Eye at A (m)"
    open val targetB = "Target at B (m)"
    open val radioTapA = "Tap the map to place A, the first antenna."
    open val sightTapA = "Tap the map to place A, where you stand."
    open val radioTapB = "Now tap B, the other antenna. Further taps move the picked point (tap A or B to pick it); drag a point to move it."
    open val sightTapB = "Now tap B, what you want to see. Further taps move the picked point (tap A or B to pick it); drag a point to move it."
    open val bInSight = "B is in sight from A"
    open val bHidden = "B is hidden from A"
    open fun clearsBy(height: String) = "The sight line clears the terrain by at least $height."

    /** [distance]: how far from A the obstacle is. */
    open fun blockedAt(distance: String, ground: String, above: String) =
        "Blocked $distance from A by ground at $ground, $above above the sight line."
    open val blockedByTerrain = "Blocked by terrain."
    open val sightNote = "Bare terrain with Earth curvature and refraction; trees and buildings aren't included."

    /** A point on the line-of-sight graph: whether A sees the ground there. */
    open val seenFromA = "Seen from A"
    open val hiddenFromA = "Hidden from A"

    // ---- buildings and trees on the sight line ----
    open val buildingsAndTrees = "Buildings and trees"
    open val buildingsAndTreesDetail = "From the offline map, in the way of the sight line"
    open fun clearsAllBy(height: String) = "The sight line clears the terrain, buildings and trees by at least $height."

    /** [what]: [aBuilding], [woods]…; [height]: its height ("14 m", "about 15 m"); [distance]: how far from A. */
    open fun blockedByCover(what: String, distance: String, height: String, above: String) =
        "Blocked $distance from A by $what $height high, $above above the sight line."
    open val bareWouldSee = "Over bare terrain, B would be in sight."

    /** A height the map doesn't give: the usual one for such a thing. */
    open fun about(height: String) = "about $height"
    open val aBuilding = "a building"
    open val woods = "woods"
    open val anOrchard = "an orchard"
    open val scrub = "scrub"
    open val aTree = "a tree"

    /** Names in the side view's key, and where it's pointed at. */
    open val buildingName = "Building"
    open val woodsName = "Woods"
    open val orchardName = "Orchard"
    open val scrubName = "Scrub"
    open val treeName = "Tree"
    open val buildingsKey = "Buildings"
    open val treesKey = "Trees"
    open val orchardsKey = "Orchards"
    open val sightNoteSurface = "Terrain with Earth curvature and refraction, and the offline map's buildings and trees " +
        "(at usual heights where the map gives none)."
    open val sightNoteNoMap = "Bare terrain with Earth curvature and refraction: there's no offline map here for buildings and trees."
    open val radioNoteSurface = "Terrain with radio's 4/3 Earth radius, and the offline map's buildings and trees (at usual " +
        "heights where the map gives none); antenna gain and cable loss aren't included. The extra loss is the tightest " +
        "point as a single knife edge (ITU-R P.526)."

    /** What stands at a radio link's tightest point, starting a sentence: [coverHigh] of [aBuildingStart]… */
    open fun coverHigh(what: String, height: String) = "$what $height high"
    open val aBuildingStart = "A building"
    open val woodsStart = "Woods"
    open val anOrchardStart = "An orchard"
    open val scrubStart = "Scrub"
    open val aTreeStart = "A tree"

    /** Like [fresnelPartly], where [what] ([coverHigh]) stands at the tightest point. */
    open fun fresnelPartlyBy(what: String, at: String, percent: String, extraDb: Int) =
        "$what, $at from A, reaches into the Fresnel zone: only $percent of it is clear. " +
            "Expect about $extraDb dB of extra loss."

    /** Like [fresnelAbove], where [what] ([coverHigh]) stands at the tightest point. */
    open fun fresnelAboveBy(what: String, at: String, above: String, extraDb: Int) =
        "$what, $at from A, rises $above above the direct line between the antennas. " +
            "Expect about $extraDb dB of extra loss (diffraction over it); the signal may still get through."

    /** Zooming the side view in and out. */
    open val zoomInProfile = "Zoom in"
    open val zoomOutProfile = "Zoom out"

    /** Under the side view: its ends are handles. */
    open val dragHeights = "Drag A's or B's end up or down to change its height."

    // ---- radio link ----
    open val radioBlocked = "Radio path blocked"
    open val radioClear = "Clear radio path"
    open val fresnelPartlyBlocked = "Fresnel zone partly blocked"
    open val fresnelAllClear = "The whole first Fresnel zone is clear of the terrain."

    /** [percent]: "75%"; [at]: the tightest point's distance from A. */
    open fun fresnelMostlyClear(percent: String, at: String) =
        "At least $percent of the first Fresnel zone is clear (the rule of thumb is 60%); tightest $at from A."

    /** [at]: the tightest point's distance from A; [percent]: "35%". */
    open fun fresnelPartly(at: String, percent: String, extraDb: Int) =
        "The ground $at from A reaches into the Fresnel zone: only $percent of it is clear. " +
            "Expect about $extraDb dB of extra loss."

    /** [at]: the tightest point's distance from A. */
    open fun fresnelAbove(at: String, above: String, extraDb: Int) =
        "The ground $at from A rises $above above the direct line between the antennas. " +
            "Expect about $extraDb dB of extra loss (diffraction over it); the signal may still get through."

    /** [terrainDb]: null when the terrain adds no loss. */
    open fun pathLoss(totalDb: Int, freeSpaceDb: Int, terrainDb: Int?, midRadius: String) =
        "Path loss about $totalDb dB: free space $freeSpaceDb dB" +
            (if (terrainDb != null) " + terrain $terrainDb dB" else "") +
            ". The first Fresnel zone is $midRadius in radius halfway."
    open val radioNote = "Bare terrain, with radio's 4/3 Earth radius; trees, buildings, antenna gain and cable loss aren't " +
        "included. Terrain loss is the tightest point as a single knife edge (ITU-R P.526)."
    /** A point on the radio link's graph: [percent] ("75%") of the first Fresnel zone's radius is clear there. */
    open fun zoneClearHere(percent: String) = "Fresnel zone $percent clear"

    /** A point on the radio link's graph where the ground reaches above the antennas' direct line. */
    open val groundAboveLine = "Ground above the direct line"
    open val otherFrequency = "Other frequency…"
    open val chooseFrequency = "Choose a frequency"

    // ---- frequency bands (the others are names: LoRa 433 MHz (EU433), PMR446, FRS / GMRS…) ----
    open val bandVhfAmateur = "VHF 2 m (amateur)"
    open val bandMarineVhf = "Marine VHF"
    open val band5800 = "5.8 GHz (Wi-Fi, video)"

    // ---- higher ground near A ----
    open fun higherGround(higher: String, away: String) =
        "Ground $higher higher is $away away and may block the view (terrain data rounds off summits)."
    open val moveAUp = "Move A up"

    // ---- terrain needed ----
    /** While the area's terrain downloads: [done] of [total] 1° cells. */
    open fun gettingTerrain(done: Int, total: Int) =
        "Getting the terrain data for this area" + (if (total > 1) " ($done of $total)" else "") + "…"
    open val terrainNeeded = "This needs terrain data for the area. Download it with the map (Offline maps → ⋮ → Terrain)."

    /** The button that goes to where terrain is downloaded. */
    open val getTerrain = "Get"
    open val terrainNoConnection = "Couldn't get the terrain data for this area (no connection?)."

    /** What the tools' terrain download is called in the download progress. */
    open val thisArea = "this area"

    // ---- viewshed ----
    open val observer = "Observer"
    open val observeFromMyLocation = "Observe from my location"
    open fun radius(distance: String) = "Radius $distance"
    open val eyeHeight = "Eye height (m)"
    open val targetHeight = "Target height (m)"
    open val viewshedTap = "Tap the map where you'll stand. Green ground is in sight, red is hidden."
    open fun percentInSight(percent: Int) = "$percent% in sight"

    /** Next to "40% in sight": "within 3.0 km". */
    open fun within(distance: String) = "within $distance"

    /** The legend's colours. */
    open val seen = "seen"
    open val hidden = "hidden"

    /** [targetHeight]: "1.7 m", or null when looking at the ground itself; [eyeHeight]: "1.7 m". */
    open fun viewshedNote(targetHeight: String?, eyeHeight: String) =
        (if (targetHeight != null) "Where something $targetHeight tall would be seen" else "Ground in sight") +
            " from $eyeHeight above A. Bare terrain only; trees and buildings aren't included."

    // ---- coordinate formats (UTM, MGRS and Plus Code are names) ----
    open val formatDecimalDegrees = "Decimal degrees"
    open val formatDegreesMinutes = "Degrees & minutes"
    open val formatDms = "Degrees, minutes, seconds"
    open val formatIsraelGrid = "Israel grid (ITM)"
    open val formatMaidenhead = "Maidenhead locator"
    open val formatWebMercator = "Web Mercator (EPSG:3857)"
    open val formatEcef = "ECEF X Y Z (metres)"
    open val formatBritishGrid = "British National Grid"
    open val formatIrishGrid = "Irish grid (ITM)"
    open val formatSwissGrid = "Swiss grid (LV95)"
    open val formatDutchGrid = "Dutch grid (RD)"
    open val formatLambert93 = "France, Lambert 93"

    /** The converter: what the typed coordinates are read as, the formats shown, which point. */
    open val readAsLabel = "Read as"
    open val readAsAutomatic = "Any format (automatic)"
    open val findFormat = "Find a format"
    open val showingMyLocation = "Your location, in every format:"
    open val showingMapCentre = "The map's centre, in every format:"
    open val noFormatFound = "No format by that name."
    open val notCoveredHere = "Doesn't cover this place"
    open fun forExample(sample: String) = "e.g. $sample"

    // ---- coordinate converter ----
    open val couldntReadCoords =
        "Couldn't read that. Try 31.7767 35.2345, N31 46.602 E35 14.070, 36R YA 11594 17858, 222304 631558 or 8G3QQ6GM+MR."
    open val coordsPlaceholder = "Type or paste coordinates, any format"
    open val findCoords = "Find these coordinates"
    open val myLocation = "My location"
    open val mapCentre = "Map centre"
    open val sharePoint = "Share this point"
    open val coordsHint = "Tap the map, use your location or the map centre, or type coordinates above."

    /** The format typed coordinates were read as: "Read as MGRS". */
    open fun readAs(format: String) = "Read as $format"

    /** After "Read as …": the point's ground height. */
    open fun groundHeight(height: String) = "height $height"
    open fun copyFormat(format: String) = "Copy $format"
    open val coordsNote = "The selected format is used on pins and cards. ITM uses the EPSG Israel 1993 transformation (±0.5 m)."
}

/** Hebrew. */
object ToolsTextsHe : ToolsTexts() {
    /** Right-to-left mark: a text that starts with a Latin letter ("A", "B") still reads right to left. */
    private const val RLM = "‏"

    override val modeAzimuth = "אזימוט"
    override val modeSight = "קו ראייה"
    override val modeViewshed = "שדה ראייה"
    override val modeCoords = "נ״צ"
    override val modeBasin = "אגן ניקוז"
    override val basinHint = "יש להקיש על ערוץ של נחל כדי לראות את אגן הניקוז שלו: כל השטח שמי הגשם שלו זורמים אליו."
    override val basinTapMap = "יש להקיש על ערוץ נחל"
    override val closeTools = "סגירת כלי המפה"

    override fun chipTapMap(name: String) = "$RLM$name: הקשה במפה"
    override fun chipHeight(name: String, height: String) = "$RLM$name · $height"
    override fun putAtMyLocation(point: String) = "הצבת $point במיקום שלי"
    override val swapAB = "החלפה בין A ל־B"
    override val placeBByBearing = "הצבת B לפי אזימוט ומרחק מ־A"

    override val measureTapA = "יש להקיש על המפה כדי להציב את A, הנקודה שממנה מודדים."
    override val measureTapB = "עכשיו יש להקיש כדי להציב את B. הקשות נוספות מזיזות את הנקודה שנבחרה (הקשה על A או B בוחרת בה); אפשר גם לגרור נקודה."
    override fun otherNorthMilsBack(trueOther: Boolean, other: String, mils: Int?, back: String) =
        (if (trueOther) "אמיתי" else "מגנטי") + " $other" + (if (mils != null) " · $mils אלפיות" else "") + " · אזימוט חוזר $back"
    override fun heightChange(from: String, to: String, delta: String, angle: String, slant: String?) =
        "גובה $from ← $to · ${ltr("Δ $delta")} · ${ltr("$angle°")}" +
            (if (slant != null) " · מרחק אלכסוני $slant" else "")
    override fun bearingNote(magnetic: Boolean, declination: String) =
        if (magnetic) "לפי צפון מגנטי, כמו שהמצפן מכוון: האזימוט האמיתי לאורך המעגל הגדול פחות הסטייה המגנטית ב־A במודל WMM (${ltr("$declination°")})."
        else "לפי צפון אמיתי, כמו שהמצפן מכוון, לאורך המעגל הגדול; המגנטי לפי הסטייה המגנטית ב־A במודל WMM (${ltr("$declination°")})."

    override val placeBTitle = "הצבת B ביחס ל־A"
    override val degrees = "מעלות"
    override val mils6400 = "אלפיות (6400)"
    override val bearingMils = "אזימוט (אלפיות)"
    override val bearingDegrees = "אזימוט (°)"
    override val magneticBearing = "אזימוט מגנטי (מצפן)"
    override val distanceField: String get() = "מרחק במטרים (או למשל ${ltr("2.5 km")})"
    override val placeB = "הצבת B"

    override val radioLink = "קישור רדיו"
    override val radioLinkDetail = "אנטנות ב־A וב־B, אזור פרנל והנחתת מסלול"
    override val antennaA = "גובה אנטנה ב־A (מ׳)"
    override val antennaB = "גובה אנטנה ב־B (מ׳)"
    override val eyeA = "גובה עין ב־A (מ׳)"
    override val targetB = "גובה מטרה ב־B (מ׳)"
    override val radioTapA = "יש להקיש על המפה כדי להציב את A, האנטנה הראשונה."
    override val sightTapA = "יש להקיש על המפה כדי להציב את A, המקום שבו עומדים."
    override val radioTapB = "עכשיו יש להקיש כדי להציב את B, האנטנה השנייה. הקשות נוספות מזיזות את הנקודה שנבחרה (הקשה על A או B בוחרת בה); אפשר גם לגרור נקודה."
    override val sightTapB = "עכשיו יש להקיש כדי להציב את B, מה שרוצים לראות. הקשות נוספות מזיזות את הנקודה שנבחרה (הקשה על A או B בוחרת בה); אפשר גם לגרור נקודה."
    override val bInSight = "רואים את B מ־A"
    override val bHidden = "לא רואים את B מ־A"
    override fun clearsBy(height: String) = "קו הראייה עובר לפחות $height מעל פני השטח."
    override fun blockedAt(distance: String, ground: String, above: String) =
        "חסום במרחק $distance מ־A, בקרקע בגובה $ground שמתנשאת $above מעל קו הראייה."
    override val blockedByTerrain = "פני השטח חוסמים את קו הראייה."
    override val sightNote = "לפי פני השטח בלבד, כולל עקמומיות כדור הארץ ושבירת האור; עצים ומבנים לא נלקחים בחשבון."
    override val seenFromA = "נראה מ־A"
    override val hiddenFromA = "מוסתר מ־A"

    override val buildingsAndTrees = "מבנים ועצים"
    override val buildingsAndTreesDetail = "מהמפה האופליין, כמכשולים על קו הראייה"
    override fun clearsAllBy(height: String) = "קו הראייה עובר לפחות $height מעל פני השטח, המבנים והעצים."
    override fun blockedByCover(what: String, distance: String, height: String, above: String) =
        "חסום במרחק $distance מ־A על ידי $what בגובה $height, $above מעל קו הראייה."
    override val bareWouldSee = "בלי המבנים והעצים היה אפשר לראות את B."
    override fun about(height: String) = "כ־$height"
    override val aBuilding = "בניין"
    override val woods = "יער"
    override val anOrchard = "מטע"
    override val scrub = "חורש"
    override val aTree = "עץ"
    override val buildingName = "בניין"
    override val woodsName = "יער"
    override val orchardName = "מטע"
    override val scrubName = "חורש"
    override val treeName = "עץ"
    override val buildingsKey = "מבנים"
    override val treesKey = "עצים"
    override val orchardsKey = "מטעים"
    override val sightNoteSurface = "לפי פני השטח, כולל עקמומיות כדור הארץ ושבירת האור, ולפי המבנים והעצים שבמפה האופליין " +
        "(בגובה מקובל כשהמפה לא מציינת גובה)."
    override val sightNoteNoMap = "לפי פני השטח בלבד, כולל עקמומיות כדור הארץ ושבירת האור: אין כאן מפה אופליין למבנים ולעצים."
    override val radioNoteSurface = "לפי פני השטח, ברדיוס כדור ארץ אפקטיבי של 4/3 כמקובל ברדיו, ולפי המבנים והעצים שבמפה " +
        "האופליין (בגובה מקובל כשהמפה לא מציינת גובה); הגבר אנטנות והפסדי כבלים לא נלקחים בחשבון. ההנחתה הנוספת " +
        "מחושבת בנקודה הצרה ביותר כשפת סכין יחידה (ITU-R P.526)."
    override fun coverHigh(what: String, height: String) = "$what בגובה $height"
    override val aBuildingStart = "בניין"
    override val woodsStart = "יער"
    override val anOrchardStart = "מטע"
    override val scrubStart = "חורש"
    override val aTreeStart = "עץ"
    override fun fresnelPartlyBy(what: String, at: String, percent: String, extraDb: Int) =
        "$what, במרחק $at מ־A, נכנס לאזור פרנל: רק $percent ממנו פנוי. " +
            "צפויה הנחתה נוספת של כ־${ltr("$extraDb dB")}."
    override fun fresnelAboveBy(what: String, at: String, above: String, extraDb: Int) =
        "$what, במרחק $at מ־A, מתנשא ${ltr(above)} מעל הקו הישר בין האנטנות. " +
            "צפויה הנחתה נוספת של כ־${ltr("$extraDb dB")} (עקיפה מעל המכשול); ייתכן שהאות עדיין יעבור."
    override val zoomInProfile = "הגדלה"
    override val zoomOutProfile = "הקטנה"
    override val dragHeights = "אפשר לגרור את הקצה של A או של B למעלה או למטה כדי לשנות את הגובה שלו."

    override val radioBlocked = "נתיב הרדיו חסום"
    override val radioClear = "נתיב רדיו פנוי"
    override val fresnelPartlyBlocked = "אזור פרנל חסום חלקית"
    override val fresnelAllClear = "אזור פרנל הראשון פנוי כולו מפני השטח."
    override fun fresnelMostlyClear(percent: String, at: String) =
        "לפחות $percent מאזור פרנל הראשון פנוי (כלל האצבע הוא 60%); המקום הצר ביותר במרחק $at מ־A."
    override fun fresnelPartly(at: String, percent: String, extraDb: Int) =
        "הקרקע במרחק $at מ־A נכנסת לאזור פרנל: רק $percent ממנו פנוי. " +
            "צפויה הנחתה נוספת של כ־${ltr("$extraDb dB")}."
    override fun fresnelAbove(at: String, above: String, extraDb: Int) =
        "הקרקע במרחק $at מ־A מתנשאת ${ltr(above)} מעל הקו הישר בין האנטנות. " +
            "צפויה הנחתה נוספת של כ־${ltr("$extraDb dB")} (עקיפה מעל המכשול); ייתכן שהאות עדיין יעבור."
    override fun pathLoss(totalDb: Int, freeSpaceDb: Int, terrainDb: Int?, midRadius: String) =
        "הנחתת מסלול של כ־${ltr("$totalDb dB")}: מרחב חופשי ${ltr("$freeSpaceDb dB")}" +
            (if (terrainDb != null) " + פני השטח ${ltr("$terrainDb dB")}" else "") +
            ". רדיוס אזור פרנל הראשון באמצע הדרך: ${ltr(midRadius)}."
    override val radioNote = "לפי פני השטח בלבד, ברדיוס כדור ארץ אפקטיבי של 4/3 כמקובל ברדיו; עצים, מבנים, הגבר אנטנות " +
        "והפסדי כבלים לא נלקחים בחשבון. הנחתת פני השטח מחושבת בנקודה הצרה ביותר כשפת סכין יחידה (ITU-R P.526)."
    override fun zoneClearHere(percent: String) = "אזור פרנל פנוי ב־$percent"
    override val groundAboveLine = "הקרקע מעל הקו הישיר"
    override val otherFrequency = "תדר אחר…"
    override val chooseFrequency = "בחירת תדר"

    override val bandVhfAmateur = "VHF 2 מ׳ (חובבי רדיו)"
    override val bandMarineVhf = "VHF ימי"
    override val band5800 = "5.8 GHz (Wi-Fi, וידאו)"

    override fun higherGround(higher: String, away: String) =
        "במרחק ${ltr(away)} יש קרקע גבוהה יותר ב־${ltr(higher)} שעלולה להסתיר את הנוף (נתוני הגובה מעגלים פסגות)."
    override val moveAUp = "העלאת A"

    override fun gettingTerrain(done: Int, total: Int) =
        "מוריד נתוני גובה לאזור הזה" + (if (total > 1) " ($done מתוך $total)" else "") + "…"
    override val terrainNeeded = "לשם כך צריך נתוני גובה של האזור. אפשר להוריד אותם עם המפה (מפות אופליין ← ⋮ ← נתוני גובה)."
    override val getTerrain = "הורדה"
    override val terrainNoConnection = "לא ניתן היה להוריד את נתוני הגובה לאזור הזה (אין חיבור לאינטרנט?)."
    override val thisArea = "האזור הזה"

    override val observer = "נקודת תצפית"
    override val observeFromMyLocation = "תצפית מהמיקום שלי"
    override fun radius(distance: String) = "רדיוס $distance"
    override val eyeHeight = "גובה עין (מ׳)"
    override val targetHeight = "גובה מטרה (מ׳)"
    override val viewshedTap = "יש להקיש על המפה במקום שממנו מסתכלים. שטח ירוק נראה משם, אדום מוסתר."
    override fun percentInSight(percent: Int) = "$percent% נראה"
    override fun within(distance: String) = "ברדיוס $distance"
    override val seen = "נראה"
    override val hidden = "מוסתר"
    override fun viewshedNote(targetHeight: String?, eyeHeight: String) =
        (if (targetHeight != null) "המקומות שבהם עצם בגובה $targetHeight ייראה" else "השטח הנראה") +
            " מגובה $eyeHeight מעל A. לפי פני השטח בלבד; עצים ומבנים לא נלקחים בחשבון."

    override val formatDecimalDegrees = "מעלות עשרוניות"
    override val formatDegreesMinutes = "מעלות ודקות"
    override val formatDms = "מעלות, דקות ושניות"
    override val formatIsraelGrid = "רשת ישראל החדשה (ITM)"
    override val formatMaidenhead = "לוקטור Maidenhead"
    override val formatWebMercator = "Web Mercator ‏(EPSG:3857)"
    override val formatEcef = "ECEF ‏X Y Z (מטרים)"
    override val formatBritishGrid = "הרשת הלאומית הבריטית"
    override val formatIrishGrid = "רשת אירלנד (ITM)"
    override val formatSwissGrid = "רשת שווייץ (LV95)"
    override val formatDutchGrid = "רשת הולנד (RD)"
    override val formatLambert93 = "צרפת, Lambert 93"
    override val readAsLabel = "לקרוא כ־"
    override val readAsAutomatic = "כל פורמט (אוטומטי)"
    override val findFormat = "חיפוש פורמט"
    override val showingMyLocation = "המיקום שלך, בכל הפורמטים:"
    override val showingMapCentre = "מרכז המפה, בכל הפורמטים:"
    override val noFormatFound = "אין פורמט בשם הזה."
    override val notCoveredHere = "לא מכסה את המקום הזה"
    override fun forExample(sample: String) = "לדוגמה $sample"

    override val couldntReadCoords: String
        get() = "לא ניתן לזהות את הקואורדינטות. אפשר לנסות למשל ${ltr("31.7767 35.2345")}, " +
            "${ltr("N31 46.602 E35 14.070")}, ${ltr("36R YA 11594 17858")}, ${ltr("222304 631558")} או ${ltr("8G3QQ6GM+MR")}."
    override val coordsPlaceholder = "הקלדה או הדבקה של קואורדינטות, בכל פורמט"
    override val findCoords = "חיפוש הקואורדינטות"
    override val myLocation = "המיקום שלי"
    override val mapCentre = "מרכז המפה"
    override val sharePoint = "שיתוף הנקודה"
    override val coordsHint = "אפשר להקיש על המפה, להשתמש במיקום הנוכחי או במרכז המפה, או להקליד קואורדינטות למעלה."
    override fun readAs(format: String) = "זוהה בפורמט $format"
    override fun groundHeight(height: String) = "גובה $height"
    override fun copyFormat(format: String) = "העתקת $format"
    override val coordsNote = "הפורמט שנבחר מוצג בסיכות ובכרטיסים. ההמרה ל־ITM לפי טרנספורמציית Israel 1993 של EPSG (±0.5 מ׳)."
}
