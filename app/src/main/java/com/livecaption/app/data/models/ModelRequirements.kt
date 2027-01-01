package com.livecaption.app.data.models

/** Evaluates one selected language's model list, treating speech models as alternatives. */
object ModelRequirements {
    fun missing(models: List<ModelManager.ModelSpec>, installed: Set<String>, isLowRam: Boolean): List<ModelManager.ModelSpec> {
        val required = models.filter { it.required && it.type != "asr" && it.id !in installed }
        val speech = models.filter { it.type == "asr" && (!isLowRam || !it.requiresHighMemory) }
        val missingSpeech = if (speech.any { it.id in installed }) emptyList()
            else listOfNotNull(speech.firstOrNull { it.required } ?: speech.firstOrNull())
        return required + missingSpeech
    }

    fun isSatisfied(models: List<ModelManager.ModelSpec>, installed: Set<String>, isLowRam: Boolean): Boolean =
        models.any { it.type == "vad" && it.required } &&
            models.any { it.type == "asr" && (!isLowRam || !it.requiresHighMemory) && it.id in installed } &&
            missing(models, installed, isLowRam).isEmpty()
}
