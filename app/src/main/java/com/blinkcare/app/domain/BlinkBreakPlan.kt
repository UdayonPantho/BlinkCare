package com.blinkcare.app.domain

enum class BreakStageType {
    SLOW_BLINKS,
    SQUEEZE_BLINKS,
    FAR_FOCUS,
    EYE_CIRCLES
}

data class BreakStageSpec(
    val type: BreakStageType,
    val stepNumber: Int,
    val title: String,
    val shortLabel: String,
    val durationSeconds: Int,
    val instruction: String,
    val reps: Int = 1
)

/**
 * Defines the structured 60-second BlinkCare Break:
 * 1. Slow blinks (15s) — 5 reps: close gently, pause 2s, open.
 * 2. Squeeze blinks (15s) — 4 reps (3–5x): close, lightly squeeze 2s, relax & open.
 * 3. Far focus (20s) — look ~20 ft (6 m) away and blink naturally.
 * 4. Eye circles (10s) — head still, circle eyes slowly once clockwise, once counter-clockwise.
 */
object BlinkBreakPlan {
    const val TOTAL_DURATION_SECONDS = 60
    const val TOTAL_BLINKS_LOGGED = 9

    val stages: List<BreakStageSpec> = listOf(
        BreakStageSpec(
            type = BreakStageType.SLOW_BLINKS,
            stepNumber = 1,
            title = "Slow Blinks",
            shortLabel = "Slow",
            durationSeconds = 15,
            instruction = "Close your eyes gently, pause for 2 seconds, then open. Repeat 5 times.",
            reps = 5
        ),
        BreakStageSpec(
            type = BreakStageType.SQUEEZE_BLINKS,
            stepNumber = 2,
            title = "Squeeze Blinks",
            shortLabel = "Squeeze",
            durationSeconds = 15,
            instruction = "Close, lightly squeeze your lids for 2 seconds, then relax and open. Don't press hard.",
            reps = 4
        ),
        BreakStageSpec(
            type = BreakStageType.FAR_FOCUS,
            stepNumber = 3,
            title = "Far Focus",
            shortLabel = "20 ft",
            durationSeconds = 20,
            instruction = "Look at something about 20 feet (6 m) away and blink naturally.",
            reps = 1
        ),
        BreakStageSpec(
            type = BreakStageType.EYE_CIRCLES,
            stepNumber = 4,
            title = "Eye Circles",
            shortLabel = "Circles",
            durationSeconds = 10,
            instruction = "Keep your head still and slowly circle your eyes once clockwise, then counter-clockwise.",
            reps = 2
        )
    )
}
