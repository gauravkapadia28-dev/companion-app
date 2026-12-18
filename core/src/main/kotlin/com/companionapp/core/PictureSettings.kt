package com.companionapp.core

/**
 * Pictures settings (round 2, steps B6 to B8): the behaviour's images block with the phone's two overrides
 * on top. The picture switch on Settings > Pictures is the one thing that turns pictures on, and the
 * per-image limit can only ever make the behaviour's $0.05 hard limit lower, never higher.
 */
object PictureSettings {
    /** The lowest the phone may set the per-image limit to, in dollars. */
    const val MIN_USD_PER_IMAGE = 0.005

    /** The behaviour's images block with the phone's two overrides applied. The limit may only go down. */
    fun config(settings: UserSettings, base: ImageGenConfig): ImageGenConfig {
        val asked = settings.imagesMaxUsdPerImage ?: base.maxUsdPerImage
        val limit = minOf(base.maxUsdPerImage, asked.coerceAtLeast(MIN_USD_PER_IMAGE))
        return base.copy(enabled = settings.imagesEnabled ?: base.enabled, maxUsdPerImage = limit)
    }

    /** "Off", or "On · 2 today · $0.02". */
    fun summary(on: Boolean, picturesToday: Int, costTodayUsd: Double): String =
        if (!on) "Off" else "On · $picturesToday today · $" + "%.2f".format(costTodayUsd)
}
