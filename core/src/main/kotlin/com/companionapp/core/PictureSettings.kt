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

    /** Whether spontaneous daily pictures are enabled; null falls back to requested imagesEnabled/config. */
    fun spontaneousEnabled(settings: UserSettings, base: ImageGenConfig): Boolean {
        val requested = config(settings, base).enabled
        return settings.spontaneousImagesEnabled ?: requested
    }

    /** "Off", or "On · 2 today · $0.02". */
    fun summary(on: Boolean, picturesToday: Int, costTodayUsd: Double): String =
        if (!on) "Off" else "On · $picturesToday today · $" + "%.2f".format(costTodayUsd)

    /** "about $0.08" or "up to $0.40" for a set of [pictures] pictures: pictures x takes x per-image price, never over the limit. */
    fun estimateSetUsd(cfg: ImageGenConfig, pictures: Int, listedUsd: List<Double?>): String {
        var allKnown = true
        var perPicture = 0.0
        for (i in cfg.models.indices) {
            val listed = listedUsd.getOrNull(i)
            if (listed != null) {
                perPicture += minOf(listed, cfg.maxUsdPerImage)
            } else {
                allKnown = false
                perPicture += cfg.maxUsdPerImage
            }
        }
        val total = pictures * perPicture
        val figure = String.format(java.util.Locale.US, "%.2f", total)
        return if (allKnown) "about $$figure" else "up to $$figure"
    }
}
