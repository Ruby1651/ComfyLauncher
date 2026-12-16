package com.comfy.launcher

import android.content.pm.ApplicationInfo

/** Đoán nhóm của một app (ngân hàng, mạng xã hội…) để tự gom thư mục và gợi ý. */
object Categories {
    const val BANK = "Ngân hàng & Ví"
    const val SOCIAL = "Mạng xã hội"
    const val SHOP = "Mua sắm"
    const val VIDEO = "Giải trí"
    const val MUSIC = "Âm nhạc"
    const val PHOTO = "Ảnh & Camera"
    const val TRAVEL = "Bản đồ & Di chuyển"
    const val OFFICE = "Văn phòng"
    const val GOOGLE = "Google"
    const val TOOLS = "Tiện ích"
    const val GAME = "Trò chơi"
    const val STUDY = "Học tập"
    const val HEALTH = "Sức khỏe"
    const val NEWS = "Tin tức"

    private val rules: List<Pair<String, List<String>>> = listOf(
        BANK to listOf("bank", "vietcombank", "vcb", "techcombank", "mbbank", "bidv", "vietinbank", "tpbank",
            "vpbank", "agribank", "sacombank", "hdbank", "seabank", "eximbank", "lpbank", "namabank", "ocb",
            "vib", "msb", "shb", "abbank", "kienlong", "bacabank", "pvcombank", "cake", "timo", "momo",
            "zalopay", "vnpay", "shopeepay", "viettelmoney", "viettelpay", "payoo", "paypal", "wallet",
            "binance", "smartbanking", "ebanking", "mobilebanking", "acb"),
        SOCIAL to listOf("facebook", "katana", "orca", "messenger", "zalo", "instagram", "tiktok", "musically",
            "zhiliaoapp", "telegram", "threads", "twitter", "discord", "viber", "snapchat", "whatsapp",
            "pinterest", "reddit", "linkedin", "wechat", "skype", "lotus", "gapo", "line"),
        SHOP to listOf("shopee", "lazada", "tiki", "sendo", "amazon", "aliexpress", "taobao", "temu", "shein",
            "thegioididong", "dienmayxanh", "fptshop", "cellphones", "bachhoaxanh", "winmart", "ebay", "chotot"),
        MUSIC to listOf("spotify", "zingmp3", "nhaccuatui", "soundcloud", "deezer", "tidal", "shazam",
            "applemusic", "podcast", "music"),
        VIDEO to listOf("youtube", "netflix", "fptplay", "vieon", "tv360", "galaxyplay", "mytv", "disney",
            "primevideo", "twitch", "bilibili", "iqiyi", "wetv", "pops", "vtvgo", "video", "player"),
        PHOTO to listOf("camera", "gallery", "photos", "photo", "lightroom", "snapseed", "picsart", "capcut",
            "vsco", "beautyplus", "b612", "meitu", "canva", "inshot", "remini", "faceapp", "lensa", "snow",
            "album", "lut"),
        TRAVEL to listOf("maps", "grab", "gojek", "bevietnam", "xanhsm", "vietjet", "vietnamairlines",
            "bambooairways", "booking", "agoda", "traveloka", "airbnb", "waze", "uber", "vexere", "futa",
            "flightradar", "vietmap"),
        OFFICE to listOf("microsoft", "office", "excel", "powerpoint", "onenote", "outlook", "teams", "zoom",
            "docs", "sheets", "slides", "dropbox", "notion", "evernote", "wps", "pdf", "onedrive", "word",
            "gmail", "drive", "meet", "github"),
        STUDY to listOf("duolingo", "elsa", "quizlet", "coursera", "udemy", "khanacademy", "dictionary",
            "cambly", "lingo", "myword", "edu", "study", "school"),
        HEALTH to listOf("health", "strava", "sleep", "zepp", "garmin", "fitbit", "sohealth", "fit"),
        NEWS to listOf("vnexpress", "tuoitre", "thanhnien", "dantri", "baomoi", "kenh14", "znews", "news"),
        TOOLS to listOf("calculator", "calc", "clock", "deskclock", "files", "filemanager", "weather", "notes",
            "keep", "recorder", "compass", "flashlight", "scanner", "translate", "vpn", "calendar", "contacts",
            "dialer", "messaging", "mms", "settings", "security", "cleaner", "launcher", "browser", "chrome"),
        GOOGLE to listOf("com.google")
    )

    private val split = Regex("[^a-z0-9]+")

    fun of(packageName: String, label: String, info: ApplicationInfo?): String? {
        val pkg = packageName.lowercase()
        val lab = AppRepo.normalize(label)
        val tokens = (split.split(pkg) + split.split(lab)).filter { it.isNotEmpty() }
        val joined = pkg.replace(".", "") + " " + lab.replace(" ", "")
        if (info != null && info.category == ApplicationInfo.CATEGORY_GAME) return GAME
        for ((cat, keys) in rules) {
            for (k in keys) {
                val hit = when {
                    k.contains('.') -> pkg.startsWith(k)
                    k.length <= 4 -> tokens.any { it == k || (it.startsWith(k) && it.length <= k.length + 3) }
                    else -> joined.contains(k)
                }
                if (hit) return cat
            }
        }
        if (info != null) {
            when (info.category) {
                ApplicationInfo.CATEGORY_AUDIO -> return MUSIC
                ApplicationInfo.CATEGORY_VIDEO -> return VIDEO
                ApplicationInfo.CATEGORY_IMAGE -> return PHOTO
                ApplicationInfo.CATEGORY_SOCIAL -> return SOCIAL
                ApplicationInfo.CATEGORY_NEWS -> return NEWS
                ApplicationInfo.CATEGORY_MAPS -> return TRAVEL
                ApplicationInfo.CATEGORY_PRODUCTIVITY -> return OFFICE
            }
            if ((info.flags and ApplicationInfo.FLAG_SYSTEM) != 0) return TOOLS
        }
        return null
    }

    /** Nhóm chiếm đa số trong danh sách app. */
    fun dominant(apps: List<AppInfo>): String? =
        apps.mapNotNull { it.cat }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
}
