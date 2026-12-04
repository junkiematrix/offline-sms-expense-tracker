package com.spendsense.offlinetracker.ai

data class SlmModelSpec(
    val id: String,
    val displayName: String,
    val fileName: String,
    val downloadUrl: String,
    val approxSizeBytes: Long,
    val description: String
)

object ModelCatalog {
    val recommendedModels: List<SlmModelSpec> = listOf(
        SlmModelSpec(
            id = "gemma-3-1b-it-int4",
            displayName = "Gemma 3 1B Instruct (INT4)",
            fileName = "gemma3-1b-it-int4.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/Gemma3-1B-IT/resolve/main/gemma3-1b-it-int4.litertlm",
            approxSizeBytes = 580L * 1024L * 1024L,
            description = "Fast, compact Google model optimized for structured JSON extraction on mid-range devices."
        ),
        SlmModelSpec(
            id = "qwen-2.5-1.5b-int4",
            displayName = "Qwen 2.5 1.5B Instruct (INT4)",
            fileName = "qwen2.5-1.5b-instruct-int4.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/qwen2.5-1.5b-instruct-int4.litertlm",
            approxSizeBytes = 940L * 1024L * 1024L,
            description = "High accuracy multi-currency transaction parsing and merchant normalization."
        ),
        SlmModelSpec(
            id = "phi-4-mini-int4",
            displayName = "Phi-4 Mini Instruct (INT4)",
            fileName = "phi-4-mini-instruct-int4.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/Phi-4-mini-instruct/resolve/main/phi-4-mini-instruct-int4.litertlm",
            approxSizeBytes = 1950L * 1024L * 1024L,
            description = "Strong reasoning accuracy for complex bank and credit card SMS alerts."
        )
    )

    fun findById(id: String): SlmModelSpec =
        recommendedModels.firstOrNull { it.id == id } ?: recommendedModels.first()
}
