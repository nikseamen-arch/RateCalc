package app.ratecal.data

/** What Samsung shows at the bottom of the lock screen, where the widget may be. */
enum class BottomKind { MEDIA, MODE, LIVE }

/** Whose place the widgets give up on the lock screen, and how much of them stays visible ([level], %). */
data class YieldPrefs(
    val media: Boolean = true,
    val mode: Boolean = true,
    val live: Boolean = true,
    val level: Int = 0,
) {
    fun wants(kind: BottomKind): Boolean = when (kind) {
        BottomKind.MEDIA -> media
        BottomKind.MODE -> mode
        BottomKind.LIVE -> live
    }

    fun normalized() = copy(level = levels.minBy { kotlin.math.abs(it - level) })

    /** How visible the widgets must be now, in percent. An unlocked phone always shows them as they are. */
    fun visible(locked: Boolean, bottom: Collection<BottomKind>): Int =
        if (locked && bottom.any(::wants)) level else 100

    companion object {
        val levels = listOf(0, 15, 30, 50)
    }
}

/** Tells by its marks, never by its text, whether a notification takes the bottom of the lock screen. */
object BottomRule {
    /** Samsung puts this key into the notifications it shows as live ones. */
    const val SAMSUNG_LIVE = "android.ongoingActivityNoti.style"
    private const val MODES = "com.samsung.android.app.routines"
    private val liveApps = setOf("com.sec.android.app.clockpackage", "com.sec.android.app.voicenote")

    /**
     * "Do not disturb" is on. Samsung shows it at the bottom by itself, without a notification of the modes app.
     * [filter] is one of NotificationManager.INTERRUPTION_FILTER_*: 1 is off, 0 is unknown.
     */
    fun quiet(filter: Int): Boolean = filter in 2..4

    fun kind(app: String, ongoing: Boolean, media: Boolean, promoted: Boolean, samsungLive: Boolean, call: Boolean): BottomKind? = when {
        media -> BottomKind.MEDIA
        app == MODES && (ongoing || samsungLive) -> BottomKind.MODE
        promoted || samsungLive -> BottomKind.LIVE
        ongoing && (call || app in liveApps) -> BottomKind.LIVE
        else -> null
    }
}
