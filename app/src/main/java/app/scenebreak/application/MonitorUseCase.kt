package app.scenebreak.application

import app.scenebreak.domain.BreakDisplay
import app.scenebreak.domain.BreakDuration
import app.scenebreak.domain.MonitorEvent
import app.scenebreak.domain.MonitorStateMachine

internal interface BreakOverlay {
    fun show(remainingMillis: Long, endsAt: Long, onConfirmed: () -> Unit)
    fun hide()
    fun finishBreak() = hide()
}

internal class MonitorUseCase(
    private val overlay: BreakOverlay,
    private val onBreakStarted: (String) -> Unit = {}
) {
    private val state = MonitorStateMachine()
    private var limits = emptyMap<String, Int>()

    fun configure(limitsInSeconds: Map<String, Int>) {
        limits = limitsInSeconds
        state.retainTargets(limits.keys)
        reset()
    }

    fun reset() {
        state.reset()
        overlay.hide()
    }

    fun onEvent(event: MonitorEvent, time: Long) = render(state.accept(event, time, limits), time)

    val target get() = state.target
    val activeApp get() = state.activeApp

    fun tick(
        observedAt: Long, now: Long, excluded: Boolean = false,
        duration: BreakDuration = BreakDuration.FIVE
    ) {
        val display = state.tick(observedAt, now, limits, excluded, duration)
        // Only a timer tick with the target still active can end a visible break.
        if (display == BreakDisplay.Hidden && state.activeApp != null) {
            overlay.finishBreak()
        } else {
            render(display, now)
        }
    }

    private fun render(display: BreakDisplay, now: Long) {
        when (display) {
            BreakDisplay.Hidden -> overlay.hide()
            BreakDisplay.Unchanged -> Unit
            is BreakDisplay.Visible -> {
                display.startedFor?.let(onBreakStarted)
                overlay.show(display.remainingMillis, now + display.remainingMillis, state::acknowledgeInterruption)
            }
        }
    }
}
