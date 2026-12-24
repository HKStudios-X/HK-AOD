package com.hktamizhan.hkaod

internal enum class TextTarget(val prefix: String, val label: String, val defaultFace: String) {
    APP("app_type", "App", "system"),
    AOD("aod_type", "AOD", "STYLE_20")
}

internal enum class TextWeight(val label: String) {
    AUTO("Auto"), REGULAR("Regular"), BOLD("Bold")
}

internal data class TextProfile(
    val face: String,
    val percent: Int = 100,
    val weight: TextWeight = TextWeight.AUTO
) {
    val scale: Float get() = percent / 100f

    companion object {
        fun restore(target: TextTarget, face: String?, percent: Int, weight: String?, faces: Set<String>) =
            TextProfile(
                face?.takeIf { it in faces } ?: target.defaultFace,
                percent.takeIf { it in 85..125 && it % 5 == 0 } ?: 100,
                TextWeight.entries.firstOrNull { it.name == weight } ?: TextWeight.AUTO
            )
    }
}
