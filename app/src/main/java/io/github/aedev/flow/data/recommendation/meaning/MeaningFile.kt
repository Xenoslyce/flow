package io.github.aedev.flow.data.recommendation.meaning

import io.github.aedev.flow.data.recommendation.models.ModelPart

/**
 * Fork (Milestone 2): where the meaning model comes from. It's Minish Lab's potion-base-8M (MIT License), a Model2Vec
 * model: one 256-number vector per word piece, and a sentence's meaning is the average of its pieces'. Downloaded once
 * from Hugging Face at a fixed revision the first time it's turned on, each file checked against its SHA-256.
 */
internal object MeaningFile {
    private const val BASE = "https://huggingface.co/minishlab/potion-base-8M/resolve/bf8b056651a2c21b8d2565580b8569da283cab23"

    val MODEL =
        ModelPart(
            url = "$BASE/model.safetensors",
            size = 30_236_760L,
            sha256 = "f65d0f325faadc1e121c319e2faa41170d3fa07d8c89abd48ca5358d9a223de2",
        )

    val TOKENIZER =
        ModelPart(
            url = "$BASE/tokenizer.json",
            size = 683_666L,
            sha256 = "e67e803f624fb4d67dea1c730d06e1067e1b14d830e2c2202569e3ef0f70bb50",
        )
}
