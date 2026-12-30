package app.scenebreak.presentation

import app.scenebreak.R

internal class LandscapeScenes {
    private val photos = mutableListOf(
        R.drawable.scene_lake, R.drawable.scene_dunes, R.drawable.scene_canyon,
        R.drawable.scene_ridges, R.drawable.scene_ferns, R.drawable.scene_waves,
        R.drawable.scene_valley, R.drawable.scene_snow, R.drawable.scene_pier
    )
    private var index = photos.size
    private var previous: Int? = null
    private val active = mutableMapOf<Long, Int>()

    // Breaks for different monitored apps can overlap.
    fun drawable(endsAt: Long, now: Long): Int {
        active[endsAt]?.let { return it }
        active.keys.removeAll { it <= now }
        if (index == photos.size) {
            photos.shuffle()
            if (photos.first() == previous) {
                java.util.Collections.swap(photos, 0, 1)
            }
            index = 0
        }
        val photo = photos[index++]
        previous = photo
        active[endsAt] = photo
        return photo
    }
}
