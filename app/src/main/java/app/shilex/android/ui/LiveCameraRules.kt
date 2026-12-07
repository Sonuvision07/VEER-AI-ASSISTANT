package app.shilex.android.ui

/** Pure rules for the live camera, unit-tested. */
object LiveCameraRules {
    /** About one picture a second is plenty for "what is this?". */
    const val FRAME_EVERY_MS = 1_000L

    /** The camera closes by itself after this long, so it is never left sending in the background. */
    const val MAX_MS = 5 * 60 * 1000L

    const val MAX_SIDE = 640
    const val QUALITY = 70

    fun shouldSend(nowMs: Long, lastMs: Long): Boolean = lastMs <= 0 || nowMs - lastMs >= FRAME_EVERY_MS

    const val START_NOTE =
        "The live camera is now on: you receive a picture from the phone's camera about once a second. " +
            "Do NOT speak about the pictures by yourself, not even to greet or describe. Stay silent until the user asks something " +
            "(\"ye kya hai\", \"isse padho\", \"kitne hain\"), then answer about what you see right now, briefly."

    const val STOP_NOTE = "The live camera is now off. You no longer see anything; if asked, say the camera is closed."
}
