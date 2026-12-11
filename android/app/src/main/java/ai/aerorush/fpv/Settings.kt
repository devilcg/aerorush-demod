package ai.aerorush.fpv

import android.content.Context

/** Persisted user settings (SharedPreferences). */
class Settings(ctx: Context) {
    private val p = ctx.getSharedPreferences("aerorush", Context.MODE_PRIVATE)

    var color: Boolean
        get() = p.getBoolean("color", true)
        set(v) { p.edit().putBoolean("color", v).apply() }

    /** 0 = Fit, 1 = Fill (crop), 2 = Stretch. */
    var fit: Int
        get() = p.getInt("fit", 0)
        set(v) { p.edit().putInt("fit", v).apply() }

    var band: String
        get() = p.getString("band", "R") ?: "R"
        set(v) { p.edit().putString("band", v).apply() }

    /** 0-based channel index within the band. */
    var channel: Int
        get() = p.getInt("channel", 7)
        set(v) { p.edit().putInt("channel", v).apply() }
}
