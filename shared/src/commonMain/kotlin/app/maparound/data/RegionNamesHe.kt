package app.maparound.data

// Made by tools/regions/make_region_names.py (Geofabrik's regions, Hebrew Wikipedia's names): don't edit by hand.

/** The regions' Hebrew names by path ("europe/germany/bayern"): [MapNames] shows them in Hebrew. */
internal object RegionNamesHe {
    private val all: Map<String, String> by lazy {
        HashMap<String, String>(594 * 2).apply {
            for (part in parts) for (line in part.lineSequence()) {
                val tab = line.indexOf('\t')
                if (tab > 0) put(line.substring(0, tab), line.substring(tab + 1))
            }
        }
    }

    operator fun get(path: String): String? = all[path]

    /** Every path named. */
    val paths: Set<String> get() = all.keys

    // "path<tab>name" lines, a string a continent (a class file's strings stay short).
    private val parts = listOf(
        """
africa	אפריקה
africa/algeria	אלג'יריה
africa/angola	אנגולה
africa/benin	בנין
africa/botswana	בוטסואנה
africa/burkina-faso	בורקינה פאסו
africa/burundi	בורונדי
africa/cameroon	קמרון
africa/canary-islands	האיים הקנריים
africa/cape-verde	כף ורדה
africa/central-african-republic	הרפובליקה המרכז-אפריקאית
africa/chad	צ'אד
africa/comores	קומורו
africa/congo-brazzaville	הרפובליקה של קונגו
africa/congo-democratic-republic	הרפובליקה הדמוקרטית של קונגו
africa/djibouti	ג'יבוטי
africa/egypt	מצרים
africa/equatorial-guinea	גינאה המשוונית
africa/eritrea	אריתריאה
africa/ethiopia	אתיופיה
africa/gabon	גבון
africa/ghana	גאנה
africa/guinea	גינאה
africa/guinea-bissau	גינאה ביסאו
africa/ivory-coast	חוף השנהב
africa/kenya	קניה
africa/lesotho	לסוטו
africa/liberia	ליבריה
africa/libya	לוב
africa/madagascar	מדגסקר
africa/malawi	מלאווי
africa/mali	מאלי
africa/mauritania	מאוריטניה
africa/mauritius	מאוריציוס
africa/morocco	מרוקו
africa/mozambique	מוזמביק
africa/namibia	נמיביה
africa/niger	ניז'ר
africa/nigeria	ניגריה
africa/rwanda	רואנדה
africa/saint-helena-ascension-and-tristan-da-cunha	סנט הלנה, אסנשן וטריסטן דה קונה
africa/sao-tome-and-principe	סאו טומה ופרינסיפה
africa/senegal-and-gambia	סנגל וגמביה
africa/seychelles	סיישל
africa/sierra-leone	סיירה לאון
africa/somalia	סומליה
africa/south-africa	דרום אפריקה
africa/south-africa-and-lesotho	דרום אפריקה ולסוטו
africa/south-sudan	דרום סודאן
africa/sudan	סודאן
africa/swaziland	אסוואטיני
africa/tanzania	טנזניה
africa/togo	טוגו
africa/tunisia	תוניסיה
africa/uganda	אוגנדה
africa/zambia	זמביה
africa/zimbabwe	זימבבואה
""",
        """
antarctica	אנטארקטיקה
""",
        """
asia	אסיה
asia/afghanistan	אפגניסטן
asia/armenia	ארמניה
asia/azerbaijan	אזרבייג'ן
asia/bangladesh	בנגלדש
asia/bhutan	בהוטן
asia/cambodia	קמבודיה
asia/china	סין
asia/china/anhui	אנחווי
asia/china/beijing	בייג'ינג
asia/china/chongqing	צ'ונגצ'ינג
asia/china/fujian	פוג'יין
asia/china/gansu	גאנסו
asia/china/guangdong	גואנגדונג
asia/china/guangxi	גואנגשי
asia/china/guizhou	גוויג'ואו
asia/china/hainan	האינאן
asia/china/hebei	חביי
asia/china/heilongjiang	חיילונגג'יאנג
asia/china/henan	חנאן
asia/china/hong-kong	הונג קונג
asia/china/hubei	חוביי
asia/china/hunan	חונאן
asia/china/inner-mongolia	מונגוליה הפנימית
asia/china/jiangsu	ג'יאנגסו
asia/china/jiangxi	ג'יאנגשי
asia/china/jilin	ג'ילין
asia/china/liaoning	ליאונינג
asia/china/macau	מקאו
asia/china/ningxia	נינגשיה
asia/china/qinghai	צ'ינגהאי
asia/china/shaanxi	שאאנשי
asia/china/shandong	שאנדונג
asia/china/shanghai	שאנגחאי
asia/china/shanxi	שאנשי
asia/china/sichuan	סצ'ואן
asia/china/tianjin	טיינג'ין
asia/china/tibet	טיבט
asia/china/xinjiang	שינג'יאנג
asia/china/yunnan	יונאן
asia/china/zhejiang	ג'ג'יאנג
asia/east-timor	מזרח טימור
asia/gcc-states	מדינות המפרץ
asia/india	הודו
asia/india/central-zone	מרכז הודו
asia/india/eastern-zone	מזרח הודו
asia/india/north-eastern-zone	צפון-מזרח הודו
asia/india/northern-zone	צפון הודו
asia/india/southern-zone	דרום הודו
asia/india/western-zone	מערב הודו
asia/indonesia	אינדונזיה
asia/indonesia/java	ג'אווה
asia/indonesia/kalimantan	קאלימנטן
asia/indonesia/maluku	איי מאלוקו
asia/indonesia/nusa-tenggara	איי סונדה הקטנים
asia/indonesia/papua	מערב גינאה החדשה
asia/indonesia/sulawesi	סולאווסי
asia/indonesia/sumatra	סומטרה
asia/iran	איראן
asia/iraq	עיראק
asia/israel-and-palestine	ישראל
asia/japan	יפן
asia/japan/chubu	צ'ובו
asia/japan/chugoku	צ'וגוקו
asia/japan/hokkaido	הוקאידו
asia/japan/kansai	קנסאי
asia/japan/kanto	קאנטו
asia/japan/kyushu	קיושו
asia/japan/shikoku	שיקוקו
asia/japan/tohoku	טוהוקו
asia/jordan	ירדן
asia/kazakhstan	קזחסטן
asia/kyrgyzstan	קירגיזסטן
asia/laos	לאוס
asia/lebanon	לבנון
asia/malaysia-singapore-brunei	מלזיה, סינגפור וברוניי
asia/maldives	המלדיביים
asia/mongolia	מונגוליה
asia/myanmar	מיאנמר
asia/nepal	נפאל
asia/north-korea	קוריאה הצפונית
asia/pakistan	פקיסטן
asia/philippines	הפיליפינים
asia/sea	דרום-מזרח אסיה
asia/south-korea	קוריאה הדרומית
asia/sri-lanka	סרי לנקה
asia/syria	סוריה
asia/taiwan	טאיוואן
asia/tajikistan	טג'יקיסטן
asia/thailand	תאילנד
asia/turkmenistan	טורקמניסטן
asia/uzbekistan	אוזבקיסטן
asia/vietnam	וייטנאם
asia/yemen	תימן
""",
        """
australia-oceania	אוסטרליה ואוקיאניה
australia-oceania/american-oceania	אוקיאניה האמריקנית
australia-oceania/american-oceania-1	אוקיאניה האמריקנית 1
australia-oceania/american-oceania-2	אוקיאניה האמריקנית 2
australia-oceania/american-oceania-3	אוקיאניה האמריקנית 3
australia-oceania/amsterdam-and-saint-paul-islands	איי אמסטרדם וסן פול
australia-oceania/australia	אוסטרליה
australia-oceania/australia/act	טריטוריית הבירה האוסטרלית
australia-oceania/australia/ashmore-cartier	איי אשמור וקרטייה
australia-oceania/australia/christmas-island	אי חג המולד
australia-oceania/australia/cocos-islands	איי קוקוס
australia-oceania/australia/coral-sea-islands	טריטוריית איי ים האלמוגים
australia-oceania/australia/heard-mcdonald	האי הרד ואיי מקדונלד
australia-oceania/australia/new-south-wales	ניו סאות' ויילס
australia-oceania/australia/norfolk-island	האי נורפוק
australia-oceania/australia/northern-territory	הטריטוריה הצפונית
australia-oceania/australia/queensland	קווינסלנד
australia-oceania/australia/south-australia	אוסטרליה הדרומית
australia-oceania/australia/tasmania	טסמניה
australia-oceania/australia/victoria	ויקטוריה
australia-oceania/australia/western-australia	אוסטרליה המערבית
australia-oceania/cook-islands	איי קוק
australia-oceania/fiji	פיג'י
australia-oceania/ile-de-clipperton	קליפרטון
australia-oceania/kerguelen-islands	איי קרגלן
australia-oceania/kiribati	קיריבטי
australia-oceania/kiribati-1	קיריבטי 1
australia-oceania/kiribati-2	קיריבטי 2
australia-oceania/kiribati-3	קיריבטי 3
australia-oceania/marshall-islands	איי מרשל
australia-oceania/micronesia	מיקרונזיה
australia-oceania/nauru	נאוארו
australia-oceania/new-caledonia	קלדוניה החדשה
australia-oceania/new-zealand	ניו זילנד
australia-oceania/new-zealand-1	ניו זילנד 1
australia-oceania/new-zealand-2	ניו זילנד 2
australia-oceania/niue	ניואה
australia-oceania/palau	פלאו
australia-oceania/papua-new-guinea	פפואה גינאה החדשה
australia-oceania/pitcairn-islands	איי פיטקרן
australia-oceania/polynesie-francaise	פולינזיה הצרפתית
australia-oceania/samoa	סמואה
australia-oceania/solomon-islands	איי שלמה
australia-oceania/tokelau	טוקלאו
australia-oceania/tonga	טונגה
australia-oceania/tuvalu	טובאלו
australia-oceania/tuvalu-1	טובאלו 1
australia-oceania/tuvalu-2	טובאלו 2
australia-oceania/vanuatu	ונואטו
australia-oceania/wallis-et-futuna	ואליס ופוטונה
""",
        """
central-america	מרכז אמריקה
central-america/anguilla	אנגווילה
central-america/antigua-and-barbuda	אנטיגואה וברבודה
central-america/aruba	ארובה
central-america/bahamas	איי בהאמה
central-america/barbados	ברבדוס
central-america/belize	בליז
central-america/bonaire	בונייר
central-america/british-virgin-islands	איי הבתולה הבריטיים
central-america/cayman-islands	איי קיימן
central-america/costa-rica	קוסטה ריקה
central-america/cuba	קובה
central-america/curacao	קוראסאו
central-america/dominica	דומיניקה
central-america/el-salvador	אל סלוודור
central-america/grenada	גרנדה
central-america/guatemala	גואטמלה
central-america/haiti-and-domrep	האיטי והרפובליקה הדומיניקנית
central-america/honduras	הונדורס
central-america/jamaica	ג'מייקה
central-america/montserrat	מונטסראט
central-america/nicaragua	ניקרגואה
central-america/panama	פנמה
central-america/saba-and-sint-eustatius	סבה וסנט אוסטטיוס
central-america/saint-barthelemy	סן ברתלמי
central-america/saint-kitts-and-nevis	סנט קיטס ונוויס
central-america/saint-lucia	סנט לוסיה
central-america/saint-martin	סן מרטן
central-america/saint-vincent-and-the-grenadines	סנט וינסנט והגרנדינים
central-america/trinidad-and-tobago	טרינידד וטובגו
central-america/turks-and-caicos-islands	איי טרקס וקייקוס
""",
        """
europe	אירופה
europe/albania	אלבניה
europe/alps	האלפים
europe/andorra	אנדורה
europe/austria	אוסטריה
europe/azores	האיים האזוריים
europe/belarus	בלארוס
europe/belgium	בלגיה
europe/bosnia-herzegovina	בוסניה והרצגובינה
europe/britain-and-ireland	בריטניה ואירלנד
europe/bulgaria	בולגריה
europe/croatia	קרואטיה
europe/cyprus	קפריסין
europe/czech-republic	צ'כיה
europe/czech-republic/jihocesky	בוהמיה הדרומית
europe/czech-republic/jihomoravsky	מוראביה הדרומית
europe/czech-republic/karlovarsky	קרלובי וארי
europe/czech-republic/kralovehradecky	הראדץ קראלובה
europe/czech-republic/liberecky	ליברץ
europe/czech-republic/moravskoslezky	מוראביה-שלזיה
europe/czech-republic/olomoucky	אולומואוץ
europe/czech-republic/pardubicky	פרדוביצה
europe/czech-republic/plzensky	פלזן
europe/czech-republic/praha	פראג
europe/czech-republic/stredocesky	מרכז בוהמיה ופראג
europe/czech-republic/ustecky	אוסטי נד לבם
europe/czech-republic/vysocina	ויסוצ'ינה
europe/czech-republic/zlinsky	זלין
europe/dach	גרמניה, אוסטריה ושווייץ
europe/denmark	דנמרק
europe/estonia	אסטוניה
europe/faroe-islands	איי פארו
europe/finland	פינלנד
europe/france	צרפת
europe/france/alsace	אלזס
europe/france/aquitaine	אקיטן
europe/france/auvergne	אוברן
europe/france/basse-normandie	נורמנדי תחתית
europe/france/bourgogne	בורגון
europe/france/bretagne	ברטאן
europe/france/centre	סנטר
europe/france/champagne-ardenne	שמפאן-ארדן
europe/france/corse	קורסיקה
europe/france/franche-comte	פראנש-קונטה
europe/france/guadeloupe	גוואדלופ
europe/france/guyane	גיאנה הצרפתית
europe/france/haute-normandie	נורמנדי עילית
europe/france/ile-de-france	איל-דה-פראנס
europe/france/languedoc-roussillon	לנגדוק-רוסיון
europe/france/limousin	לימוזן
europe/france/lorraine	לורן
europe/france/martinique	מרטיניק
europe/france/mayotte	מיוט
europe/france/midi-pyrenees	מידי-פירנה
europe/france/nord-pas-de-calais	נור-פה דה קאלה
europe/france/pays-de-la-loire	פיי דה לה לואר
europe/france/picardie	פיקרדי
europe/france/poitou-charentes	פואטו-שראנט
europe/france/provence-alpes-cote-d-azur	פרובאנס-אלפ-קוט ד'אזור
europe/france/reunion	ראוניון
europe/france/rhone-alpes	רון-אלפ
europe/georgia	גאורגיה
europe/germany	גרמניה
europe/germany/baden-wuerttemberg	באדן-וירטמברג
europe/germany/baden-wuerttemberg/freiburg-regbez	מחוז פרייבורג
europe/germany/baden-wuerttemberg/karlsruhe-regbez	מחוז קרלסרואה
europe/germany/baden-wuerttemberg/stuttgart-regbez	מחוז שטוטגרט
europe/germany/baden-wuerttemberg/tuebingen-regbez	מחוז טיבינגן
europe/germany/bayern	בוואריה
europe/germany/bayern/mittelfranken	פרנקוניה התיכונה
europe/germany/bayern/niederbayern	בוואריה תחתית
europe/germany/bayern/oberbayern	בוואריה העילית
europe/germany/bayern/oberfranken	פרנקוניה עילית
europe/germany/bayern/oberpfalz	פפאלץ עילית
europe/germany/bayern/schwaben	שוואביה
europe/germany/bayern/unterfranken	פרנקוניה התחתית
europe/germany/berlin	ברלין
europe/germany/brandenburg	ברנדנבורג
europe/germany/bremen	ברמן
europe/germany/hamburg	המבורג
europe/germany/hessen	הסן
europe/germany/mecklenburg-vorpommern	מקלנבורג-מערב פומרניה
europe/germany/niedersachsen	סקסוניה התחתונה
europe/germany/nordrhein-westfalen	נורדריין-וסטפאליה
europe/germany/nordrhein-westfalen/arnsberg-regbez	מחוז ארנסברג
europe/germany/nordrhein-westfalen/detmold-regbez	מחוז דטמולד
europe/germany/nordrhein-westfalen/duesseldorf-regbez	מחוז דיסלדורף
europe/germany/nordrhein-westfalen/koeln-regbez	מחוז קלן
europe/germany/nordrhein-westfalen/muenster-regbez	מחוז מינסטר
europe/germany/rheinland-pfalz	ריינלנד-פפאלץ
europe/germany/saarland	חבל הסאר
europe/germany/sachsen	סקסוניה
europe/germany/sachsen-anhalt	סקסוניה-אנהלט
europe/germany/schleswig-holstein	שלזוויג-הולשטיין
europe/germany/thueringen	תורינגיה
europe/great-britain	בריטניה הגדולה
europe/greece	יוון
europe/guernsey-jersey	גרנזי וג'רזי
europe/hungary	הונגריה
europe/iceland	איסלנד
europe/ireland-and-northern-ireland	אירלנד וצפון אירלנד
europe/isle-of-man	האי מאן
europe/italy	איטליה
europe/italy/centro	מרכז איטליה
europe/italy/isole	סיציליה וסרדיניה
europe/italy/nord-est	צפון-מזרח איטליה
europe/italy/nord-ovest	צפון-מערב איטליה
europe/italy/sud	דרום איטליה
europe/kosovo	קוסובו
europe/latvia	לטביה
europe/liechtenstein	ליכטנשטיין
europe/lithuania	ליטא
europe/luxembourg	לוקסמבורג
europe/macedonia	מקדוניה הצפונית
europe/malta	מלטה
europe/moldova	מולדובה
europe/monaco	מונקו
europe/montenegro	מונטנגרו
europe/netherlands	הולנד
europe/netherlands/drenthe	דרנתה
europe/netherlands/flevoland	פלבולנד
europe/netherlands/friesland	פריסלנד
europe/netherlands/gelderland	חלדרלנד
europe/netherlands/groningen	חרונינגן
europe/netherlands/limburg	לימבורג
europe/netherlands/noord-brabant	צפון בראבנט
europe/netherlands/noord-holland	צפון הולנד
europe/netherlands/overijssel	אוברייסל
europe/netherlands/utrecht	אוטרכט
europe/netherlands/zeeland	זיילנד
europe/netherlands/zuid-holland	דרום הולנד
europe/norway	נורווגיה
europe/norway/nord-norge	צפון נורווגיה
europe/norway/ostlandet	מזרח נורווגיה
europe/norway/sorlandet	דרום נורווגיה
europe/norway/svalbard-janmayen	סבאלבארד ויאן מאיין
europe/norway/trondelag	טרנדלאג
europe/norway/vestlandet	מערב נורווגיה
europe/poland	פולין
europe/poland/dolnoslaskie	שלזיה תחתית
europe/poland/kujawsko-pomorskie	קויאוויה-פומרניה
europe/poland/lodzkie	לודז'
europe/poland/lubelskie	לובלין
europe/poland/lubuskie	לובוש
europe/poland/malopolskie	פולין הקטנה
europe/poland/mazowieckie	מזוביה
europe/poland/opolskie	אופולה
europe/poland/podkarpackie	פודקרפצקיה
europe/poland/podlaskie	פודלסיה
europe/poland/pomorskie	פומרניה
europe/poland/slaskie	שלזיה
europe/poland/swietokrzyskie	שוויינטוקז'יסקיה
europe/poland/warminsko-mazurskie	ורמיה-מזוריה
europe/poland/wielkopolskie	פולין הגדולה
europe/poland/zachodniopomorskie	פומרניה המערבית
europe/portugal	פורטוגל
europe/romania	רומניה
europe/serbia	סרביה
europe/slovakia	סלובקיה
europe/slovenia	סלובניה
europe/spain	ספרד
europe/spain/andalucia	אנדלוסיה
europe/spain/aragon	אראגון
europe/spain/asturias	אסטוריאס
europe/spain/cantabria	קנטבריה
europe/spain/castilla-la-mancha	קסטיליה-לה מנצ'ה
europe/spain/castilla-y-leon	קסטיליה ולאון
europe/spain/cataluna	קטלוניה
europe/spain/ceuta	סאוטה
europe/spain/extremadura	אקסטרמדורה
europe/spain/galicia	גליסיה
europe/spain/islas-baleares	האיים הבלאריים
europe/spain/la-rioja	לה ריוחה
europe/spain/madrid	מדריד
europe/spain/melilla	מלייה
europe/spain/murcia	מורסיה
europe/spain/navarra	נווארה
europe/spain/pais-vasco	חבל הבסקים
europe/spain/valencia	ולנסיה
europe/sweden	שוודיה
europe/switzerland	שווייץ
europe/turkey	טורקיה
europe/ukraine	אוקראינה
europe/united-kingdom	הממלכה המאוחדת
europe/united-kingdom/bermuda	ברמודה
europe/united-kingdom/england	אנגליה
europe/united-kingdom/england/bedfordshire	בדפורדשייר
europe/united-kingdom/england/berkshire	ברקשייר
europe/united-kingdom/england/bristol	בריסטול
europe/united-kingdom/england/buckinghamshire	בקינגהאמשייר
europe/united-kingdom/england/cambridgeshire	קיימברידג'שייר
europe/united-kingdom/england/cheshire	צ'שייר
europe/united-kingdom/england/cornwall	קורנוול
europe/united-kingdom/england/cumbria	קאמבריה
europe/united-kingdom/england/derbyshire	דרבישייר
europe/united-kingdom/england/devon	דבון
europe/united-kingdom/england/dorset	דורסט
europe/united-kingdom/england/durham	דרהאם
europe/united-kingdom/england/east-sussex	מזרח סאסקס
europe/united-kingdom/england/east-yorkshire-with-hull	מזרח יורקשייר והאל
europe/united-kingdom/england/essex	אסקס
europe/united-kingdom/england/gloucestershire	גלוסטרשייר
europe/united-kingdom/england/greater-london	לונדון רבתי
europe/united-kingdom/england/greater-manchester	מנצ'סטר רבתי
europe/united-kingdom/england/hampshire	המפשייר
europe/united-kingdom/england/herefordshire	הרפורדשייר
europe/united-kingdom/england/hertfordshire	הרטפורדשייר
europe/united-kingdom/england/isle-of-wight	האי וייט
europe/united-kingdom/england/kent	קנט
europe/united-kingdom/england/lancashire	לנקשייר
europe/united-kingdom/england/leicestershire	לסטרשייר
europe/united-kingdom/england/lincolnshire	לינקולנשייר
europe/united-kingdom/england/merseyside	מרזיסייד
europe/united-kingdom/england/norfolk	נורפוק
europe/united-kingdom/england/north-yorkshire	צפון יורקשייר
europe/united-kingdom/england/northamptonshire	נורת'האמפטונשייר
europe/united-kingdom/england/northumberland	נורת'מברלנד
europe/united-kingdom/england/nottinghamshire	נוטינגהאמשייר
europe/united-kingdom/england/oxfordshire	אוקספורדשייר
europe/united-kingdom/england/rutland	ראטלנד
europe/united-kingdom/england/shropshire	שרופשייר
europe/united-kingdom/england/somerset	סאמרסט
europe/united-kingdom/england/south-yorkshire	דרום יורקשייר
europe/united-kingdom/england/staffordshire	סטפורדשייר
europe/united-kingdom/england/suffolk	סאפוק
europe/united-kingdom/england/surrey	סארי
europe/united-kingdom/england/tyne-and-wear	טיין אנד ויר
europe/united-kingdom/england/warwickshire	ווריקשייר
europe/united-kingdom/england/west-midlands	וסט מידלנדס
europe/united-kingdom/england/west-sussex	מערב סאסקס
europe/united-kingdom/england/west-yorkshire	מערב יורקשייר
europe/united-kingdom/england/wiltshire	וילטשייר
europe/united-kingdom/england/worcestershire	ווסטרשייר
europe/united-kingdom/falklands	איי פוקלנד
europe/united-kingdom/scotland	סקוטלנד
europe/united-kingdom/wales	ויילס
""",
        """
north-america	צפון אמריקה
north-america/canada	קנדה
north-america/canada/alberta	אלברטה
north-america/canada/british-columbia	קולומביה הבריטית
north-america/canada/british-columbia/interior-admreg	פנים קולומביה הבריטית
north-america/canada/british-columbia/island-admreg	האי ונקובר והחוף
north-america/canada/british-columbia/kootenay-admreg	קוטני
north-america/canada/british-columbia/north-admreg	צפון קולומביה הבריטית
north-america/canada/british-columbia/okanagan-admreg	אוקנגן
north-america/canada/british-columbia/southcoast-admreg	החוף הדרומי של קולומביה הבריטית
north-america/canada/manitoba	מניטובה
north-america/canada/new-brunswick	ניו ברנזוויק
north-america/canada/newfoundland-and-labrador	ניופאונדלנד ולברדור
north-america/canada/northwest-territories	הטריטוריות הצפון-מערביות
north-america/canada/nova-scotia	נובה סקוטיה
north-america/canada/nunavut	נונאווט
north-america/canada/nunavut/kitikmeot	קיטיקמאוט
north-america/canada/nunavut/kivalliq	קיוואליק
north-america/canada/nunavut/qikiqtaaluk	קיקיקטאלוק
north-america/canada/ontario	אונטריו
north-america/canada/prince-edward-island	אי הנסיך אדוארד
north-america/canada/quebec	קוויבק
north-america/canada/saskatchewan	ססקצ'ואן
north-america/canada/yukon	יוקון
north-america/greenland	גרינלנד
north-america/mexico	מקסיקו
north-america/us	ארצות הברית
north-america/us-midwest	המערב התיכון של ארצות הברית
north-america/us-northeast	צפון-מזרח ארצות הברית
north-america/us-pacific	ארצות הברית באוקיינוס השקט
north-america/us-pacific-1	ארצות הברית באוקיינוס השקט 1
north-america/us-pacific-2	ארצות הברית באוקיינוס השקט 2
north-america/us-south	דרום ארצות הברית
north-america/us-west	מערב ארצות הברית
north-america/us/alabama	אלבמה
north-america/us/alaska	אלסקה
north-america/us/alaska-1	אלסקה 1
north-america/us/alaska-2	אלסקה 2
north-america/us/arizona	אריזונה
north-america/us/arkansas	ארקנסו
north-america/us/california	קליפורניה
north-america/us/california/norcal	צפון קליפורניה
north-america/us/california/socal	דרום קליפורניה
north-america/us/colorado	קולורדו
north-america/us/connecticut	קונטיקט
north-america/us/delaware	דלאוור
north-america/us/district-of-columbia	מחוז קולומביה
north-america/us/florida	פלורידה
north-america/us/georgia	ג'ורג'יה
north-america/us/hawaii	הוואי
north-america/us/idaho	איידהו
north-america/us/illinois	אילינוי
north-america/us/indiana	אינדיאנה
north-america/us/iowa	איווה
north-america/us/kansas	קנזס
north-america/us/kentucky	קנטקי
north-america/us/louisiana	לואיזיאנה
north-america/us/maine	מיין
north-america/us/maryland	מרילנד
north-america/us/massachusetts	מסצ'וסטס
north-america/us/michigan	מישיגן
north-america/us/minnesota	מינסוטה
north-america/us/mississippi	מיסיסיפי
north-america/us/missouri	מיזורי
north-america/us/montana	מונטנה
north-america/us/nebraska	נברסקה
north-america/us/nevada	נבדה
north-america/us/new-hampshire	ניו המפשייר
north-america/us/new-jersey	ניו ג'רזי
north-america/us/new-mexico	ניו מקסיקו
north-america/us/new-york	ניו יורק
north-america/us/north-carolina	קרוליינה הצפונית
north-america/us/north-dakota	דקוטה הצפונית
north-america/us/ohio	אוהיו
north-america/us/oklahoma	אוקלהומה
north-america/us/oregon	אורגון
north-america/us/pennsylvania	פנסילבניה
north-america/us/puerto-rico	פוארטו ריקו
north-america/us/rhode-island	רוד איילנד
north-america/us/south-carolina	קרוליינה הדרומית
north-america/us/south-dakota	דקוטה הדרומית
north-america/us/tennessee	טנסי
north-america/us/texas	טקסס
north-america/us/us-virgin-islands	איי הבתולה של ארצות הברית
north-america/us/utah	יוטה
north-america/us/vermont	ורמונט
north-america/us/virginia	וירג'יניה
north-america/us/washington	וושינגטון
north-america/us/west-virginia	וירג'יניה המערבית
north-america/us/wisconsin	ויסקונסין
north-america/us/wyoming	ויומינג
""",
        """
russia	רוסיה
russia/central-fed-district	המחוז הפדרלי המרכזי
russia/crimean-fed-district	קרים
russia/far-eastern-fed-district	המזרח הרחוק הרוסי
russia/far-eastern-fed-district-1	המזרח הרחוק הרוסי 1
russia/far-eastern-fed-district-2	המזרח הרחוק הרוסי 2
russia/kaliningrad	קלינינגרד
russia/north-caucasus-fed-district	המחוז הפדרלי של צפון קווקז
russia/northwestern-fed-district	המחוז הפדרלי הצפון-מערבי
russia/siberian-fed-district	המחוז הפדרלי הסיבירי
russia/south-fed-district	המחוז הפדרלי הדרומי
russia/ural-fed-district	המחוז הפדרלי של אורל
russia/volga-fed-district	המחוז הפדרלי של הוולגה
""",
        """
south-america	דרום אמריקה
south-america/argentina	ארגנטינה
south-america/bolivia	בוליביה
south-america/brazil	ברזיל
south-america/brazil/centro-oeste	מרכז-מערב ברזיל
south-america/brazil/nordeste	צפון-מזרח ברזיל
south-america/brazil/norte	צפון ברזיל
south-america/brazil/sudeste	דרום-מזרח ברזיל
south-america/brazil/sul	דרום ברזיל
south-america/chile	צ'ילה
south-america/colombia	קולומביה
south-america/ecuador	אקוודור
south-america/guyana	גיאנה
south-america/paraguay	פרגוואי
south-america/peru	פרו
south-america/south-georgia-and-the-south-sandwich-islands	איי ג'ורג'יה הדרומית ואיי סנדוויץ' הדרומיים
south-america/suriname	סורינאם
south-america/uruguay	אורוגוואי
south-america/venezuela	ונצואלה
""",
        """
world	העולם
world/world	העולם
""",
    )
}
