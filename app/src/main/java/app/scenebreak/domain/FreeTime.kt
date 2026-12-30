package app.scenebreak.domain

import java.time.LocalTime

internal data class FreeTime(val start: LocalTime, val end: LocalTime) {
    init {
        require(start != end)
    }

    operator fun contains(time: LocalTime): Boolean =
        if (start < end) time >= start && time < end else time >= start || time < end
}
