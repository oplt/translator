package com.livecaption.app.domain.glasses

data class GlassesCapabilities(
    val canCaptureMicrophone: Boolean = false,
    val canDisplayText: Boolean = false,
    val canStreamVideo: Boolean = false
)