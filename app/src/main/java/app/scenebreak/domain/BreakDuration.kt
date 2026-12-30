package app.scenebreak.domain

internal enum class BreakDuration(val minutes: Int) {
    THREE(3), FIVE(5), TEN(10);

    val millis = minutes * 60_000L
}
