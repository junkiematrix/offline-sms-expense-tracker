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
            id = "qwen3.5-0.8b-mixed48",
            displayName = "Qwen 3.5 0.8B (Compact Mixed 4/8-bit)",
            fileName = "Qwen3.5-0.8B_mixed48_h1024.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/Qwen3.5-0.8B/resolve/main/Qwen3.5-0.8B_mixed48_h1024.litertlm",
            approxSizeBytes = 486_539_264L,
            description = "Recommended: smallest official litert-community text model (~464 MB), fast & accurate JSON extraction on CPU/GPU."
        ),
        SlmModelSpec(
            id = "gemma-3-1b-it-int4",
            displayName = "Gemma 3 1B IT (INT4)",
            fileName = "gemma3-1b-it-int4.litertlm",
            downloadUrl = "https://huggingface.co/lotapa/gemma3-1b-it-int4.litertlm/resolve/main/gemma3-1b-it-int4.litertlm",
            approxSizeBytes = 584_417_280L,
            description = "Compact Google Gemma 3 1B INT4 (~557 MB, open mirror, no Hugging Face token required)."
        ),
        SlmModelSpec(
            id = "qwen3-0.6b-jinja",
            displayName = "Qwen 3 0.6B Instruct (INT8)",
            fileName = "Qwen3-0.6B.litertlm",
            downloadUrl = "https://huggingface.co/gbpeck/Qwen3-0.6B-litertlm-jinja/resolve/main/Qwen3-0.6B.litertlm",
            approxSizeBytes = 613_442_992L,
            description = "Lightweight 0.6B text model (~585 MB, Apache-2.0) with fast non-thinking JSON mode."
        ),
        SlmModelSpec(
            id = "qwen3.5-0.8b-int8",
            displayName = "Qwen 3.5 0.8B (Full INT8)",
            fileName = "Qwen3.5-0.8B_dynamic_wi8_afp32.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/Qwen3.5-0.8B/resolve/main/Qwen3.5-0.8B_dynamic_wi8_afp32.litertlm",
            approxSizeBytes = 790_659_072L,
            description = "Higher-precision 8-bit weights (~754 MB) from official litert-community for complex SMS."
        )
    )

    fun findById(id: String): SlmModelSpec =
        recommendedModels.firstOrNull { it.id == id } ?: recommendedModels.first()
}
