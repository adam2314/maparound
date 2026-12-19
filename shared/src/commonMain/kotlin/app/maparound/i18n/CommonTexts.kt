package app.maparound.i18n

/** Texts many screens share: the tabs, common buttons, units, dates, directions, settings. */
open class CommonTexts {
    // ---- the tabs ----
    open val tabMap = "Map"
    open val tabLibrary = "Library"
    open val tabParty = "Party"
    open val tabOffline = "Offline"
    open val tabSensors = "Sensors"

    // ---- buttons and actions ----
    open val ok = "OK"
    open val cancel = "Cancel"
    open val close = "Close"
    open val done = "Done"
    open val save = "Save"
    open val delete = "Delete"
    open val edit = "Edit"
    open val rename = "Rename"
    open val add = "Add"
    open val remove = "Remove"
    open val share = "Share"
    open val copy = "Copy"
    open val open = "Open"
    open val more = "More"
    open val back = "Back"
    open val retry = "Try again"
    open val download = "Download"
    open val search = "Search"
    open val start = "Start"
    open val stop = "Stop"
    open val undo = "Undo"

    /** The website's page on what donations pay for (Settings). */
    open val supportMapAround = "Support MapAround"
    open val supportSubtitle = "Free, and it stays free: help build the offline maps and a better web app"

    /** A panel over the map: folding it away to show the map, and opening it again. */
    open val fold = "Fold away"
    open val unfold = "Unfold"
    open val showOnMap = "Show on map"
    open val notNow = "Not now"
    open val settings = "Settings"
    open val copied = "Copied"

    // ---- units ----
    open val unitM = "m"
    open val unitKm = "km"
    open val unitFt = "ft"
    open val unitMi = "mi"
    open val unitNm = "NM"
    open val unitMil = "mil"
    open val unitKmh = "km/h"
    open val unitMph = "mph"
    open val unitKnots = "kn"
    open val unitMps = "m/s"
    open val unitS = "s"
    open val unitMin = "min"
    open val unitH = "h"

    // ---- time and dates ----
    open val justNow = "Just now"
    open fun minutesAgo(n: Long) = "$n min ago"
    open fun hoursAgo(n: Long) = if (n == 1L) "1 hour ago" else "$n hours ago"
    open val yesterday = "Yesterday"
    open fun daysAgo(n: Int) = "$n days ago"
    open val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /** "Nov 3" */
    open fun monthDay(month: String, day: Int) = "$month $day"

    /** "Nov 3, 2024" */
    open fun monthDayYear(month: String, day: Int, year: Int) = "$month $day, $year"

    /** "3 Nov", as in names made from dates. */
    open fun dayMonth(day: Int, month: String) = "$day $month"

    /** "3 Nov 2024" */
    open fun dayMonthYear(day: Int, month: String, year: Int) = "$day $month $year"

    /** The time of day in 12 hours: "2:05 PM". */
    open fun timeAmPm(time: String, am: Boolean) = "$time ${if (am) "AM" else "PM"}"

    // ---- directions ----
    private val compass16 = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")

    /** The compass point of a direction in degrees (0 = north, clockwise): one of 16. */
    open fun cardinal(deg: Float): String = compass16[((norm(deg) / 22.5f) + 0.5f).toInt() % 16]

    protected fun norm(deg: Float): Float = (deg % 360f + 360f) % 360f

    // ---- not in this version yet (the web app, the iPhone) ----
    open fun recordingLater(later: String) = "Recording tracks: $later"
    open fun styleImportLater(later: String) = "Importing map styles: $later"

    // ---- settings ----
    open val language = "Language"
    open val deviceLanguage = "Device language"

    /** Under "Device language": what it is now. */
    open fun deviceLanguageNow(name: String) = "Now $name"

    // ---- at start, after the app closed unexpectedly (Android): a report for the developer ----
    open val crashedTitle = "MapAround closed unexpectedly"
    open val crashedText = "Last time, MapAround closed because of an error. A report helps fix it."
    open val stoppedTitle = "Android stopped MapAround"
    open val stoppedText = "Last time, Android stopped MapAround while it was working: sharing your location, " +
        "recording or navigating. Phones' battery savers often do this; letting MapAround run without battery " +
        "limits, in its app settings, can prevent it."

    /** [stoppedText] on a Samsung phone, which also has its own list of apps it lets run. */
    open val stoppedTextSamsung = "Last time, Android stopped MapAround while it was working: sharing your location, " +
        "recording or navigating. Samsung's battery saving often does this. To prevent it, set Battery to Unrestricted " +
        "in MapAround's app settings, and add MapAround to Never sleeping apps (Settings → Battery → Background usage limits)."
    open val reportContents = "The report has the app's and Android's versions, the phone model and how the app " +
        "ended (after an error, where in the app it happened), not your location. Your email app shows it before it's sent."
    open val appSettings = "App settings"
    open val showReport = "Show the report"
    open val hideReport = "Hide the report"
    open val sendReport = "Send report"
    open val dontSend = "Don't send"
}

/** Hebrew. */
object CommonTextsHe : CommonTexts() {
    override val tabMap = "מפה"
    override val tabLibrary = "ספרייה"
    override val tabParty = "קבוצה"
    override val tabOffline = "אופליין"
    override val tabSensors = "חיישנים"

    override val ok = "אישור"
    override val cancel = "ביטול"
    override val close = "סגירה"
    override val done = "סיום"
    override val save = "שמירה"
    override val delete = "מחיקה"
    override val edit = "עריכה"
    override val rename = "שינוי שם"
    override val add = "הוספה"
    override val remove = "הסרה"
    override val share = "שיתוף"
    override val copy = "העתקה"
    override val open = "פתיחה"
    override val more = "עוד"
    override val back = "חזרה"
    override val retry = "לנסות שוב"
    override val download = "הורדה"
    override val search = "חיפוש"
    override val start = "התחלה"
    override val stop = "עצירה"
    override val undo = "ביטול הפעולה"
    override val supportMapAround = "תמיכה ב־MapAround"
    override val supportSubtitle = "חינמית, ותישאר חינמית: אפשר לעזור לבנות את המפות לאופליין ואפליקציית רשת טובה יותר"
    override val fold = "קיפול"
    override val unfold = "פתיחה"
    override val showOnMap = "הצגה במפה"
    override val notNow = "לא עכשיו"
    override val settings = "הגדרות"
    override val copied = "הועתק"

    override val unitM = "מ׳"
    override val unitKm = "ק״מ"
    override val unitFt = "רגל"
    override val unitMi = "מייל"
    override val unitNm = "מייל ימי"
    override val unitMil = "מיל"
    override val unitKmh = "קמ״ש"
    override val unitMph = "מייל/ש׳"
    override val unitKnots = "קשר"
    override val unitMps = "מ׳/שנ׳"
    override val unitS = "שנ׳"
    override val unitMin = "דק׳"
    override val unitH = "ש׳"

    override val justNow = "עכשיו"
    override fun minutesAgo(n: Long) = "לפני $n דק׳"
    override fun hoursAgo(n: Long) = when (n) {
        1L -> "לפני שעה"
        2L -> "לפני שעתיים"
        else -> "לפני $n שעות"
    }
    override val yesterday = "אתמול"
    override fun daysAgo(n: Int) = if (n == 2) "לפני יומיים" else "לפני $n ימים"
    override val months = listOf("ינו׳", "פבר׳", "מרץ", "אפר׳", "מאי", "יוני", "יולי", "אוג׳", "ספט׳", "אוק׳", "נוב׳", "דצמ׳")
    override fun monthDay(month: String, day: Int) = "$day ב$month"
    override fun monthDayYear(month: String, day: Int, year: Int) = "$day ב$month $year"
    override fun dayMonth(day: Int, month: String) = "$day ב$month"
    override fun dayMonthYear(day: Int, month: String, year: Int) = "$day ב$month $year"
    override fun timeAmPm(time: String, am: Boolean) = "${ltr(time)} ${if (am) "לפנה״צ" else "אחה״צ"}"

    private val compass8 = listOf("צפון", "צפון־מזרח", "מזרח", "דרום־מזרח", "דרום", "דרום־מערב", "מערב", "צפון־מערב")

    /** Hebrew names the eight main directions. */
    override fun cardinal(deg: Float): String = compass8[((norm(deg) / 45f) + 0.5f).toInt() % 8]

    override fun recordingLater(later: String) = "הקלטת מסלולים: $later"
    override fun styleImportLater(later: String) = "ייבוא סגנונות מפה: $later"

    override val language = "שפה"
    override val deviceLanguage = "שפת המכשיר"
    override fun deviceLanguageNow(name: String) = "כרגע $name"

    override val crashedTitle = "MapAround נסגרה באופן לא צפוי"
    override val crashedText = "בפעם הקודמת MapAround נסגרה בגלל שגיאה. דיווח יעזור לתקן אותה."
    override val stoppedTitle = "מערכת Android עצרה את MapAround"
    override val stoppedText = "בפעם הקודמת מערכת Android עצרה את MapAround בזמן שעבדה: שיתוף המיקום, הקלטה או ניווט. " +
        "חיסכון בסוללה בטלפונים עושה זאת לעיתים קרובות; אפשר למנוע זאת אם מאפשרים ל־MapAround לפעול בלי הגבלות סוללה, " +
        "בהגדרות האפליקציה."
    override val stoppedTextSamsung = "בפעם הקודמת מערכת Android עצרה את MapAround בזמן שעבדה: שיתוף המיקום, הקלטה או ניווט. " +
        "חיסכון הסוללה של Samsung עושה זאת לעיתים קרובות. כדי למנוע זאת, בהגדרות האפליקציה של MapAround יש לבחור " +
        "בסוללה „ללא הגבלה”, ולהוסיף את MapAround לאפליקציות שאף פעם לא נכנסות למצב שינה " +
        "(הגדרות ← סוללה ← הגבלות שימוש ברקע)."
    override val reportContents = "הדיווח כולל את גרסת האפליקציה ואת גרסת Android, את דגם הטלפון ואת האופן שבו האפליקציה " +
        "נסגרה (אחרי שגיאה: איפה באפליקציה היא קרתה), בלי המיקום שלך. אפליקציית הדוא״ל שלך מציגה אותו לפני השליחה."
    override val appSettings = "הגדרות האפליקציה"
    override val showReport = "הצגת הדיווח"
    override val hideReport = "הסתרת הדיווח"
    override val sendReport = "שליחת דיווח"
    override val dontSend = "לא לשלוח"
}
