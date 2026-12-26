package io.github.aedev.flow.player.dj

import io.github.aedev.flow.data.recommendation.models.ModelPart

/**
 * Fork (Milestone 2): where the Flow DJ's own voices come from. Phonon is Gradium's 31M-parameter speech model
 * (Apache License 2.0), in its 8-bit form; Micah and Trevor are two of Gradium's own Phonon voices (Apache License 2.0).
 * All of it is downloaded once from Gradium's Hugging Face copies, pinned to one revision, and checked byte for byte.
 */
internal object PhononFiles {
    private const val MODEL = "https://huggingface.co/gradium/phonon-31m-en/resolve/92741c5b07d085ff840e26fea8ce43110b87852f/"
    private const val VOICES = "https://huggingface.co/gradium/phonon-voices/resolve/6eb682034a8b7ddf8b0cc14664975b93f1bcb403/voices/"

    /** The folder's file names, each with where it comes from. The engine expects the first three names as they are. */
    val PARTS: List<Pair<String, ModelPart>> =
        listOf(
            "config.json" to
                ModelPart(MODEL + "config.json", 4_634L, "b5d0f88353638370d94035b7d73d7d6577c0554d78f8d7ecfd40490aae39ae85"),
            "tokenizer.json" to
                ModelPart(MODEL + "tokenizer.json", 277_967L, "691a00068fa7b989f2f3e5ae5daa2d1a5bb319f2d5360deafcfb19a8bb6e7936"),
            "model.q8.gguf" to
                ModelPart(MODEL + "model.q8.gguf", 64_512_352L, "a7d9aad2cd6dc66473f24a08bc6d2939030ef4d751ef82349361fbef3272dbae"),
            DjVoice.MICAH.file to
                ModelPart(
                    VOICES + "40QrMVgAxFiUnP9f.safetensors",
                    256_136L,
                    "0de1098d1051686a138d068e83ff09deb5053328bc74ec9541a1fdb90bfc24da",
                ),
            DjVoice.TREVOR.file to
                ModelPart(
                    VOICES + "0zLApsZfVLLNaEGl.safetensors",
                    256_136L,
                    "dc1341c8937af5534e6bbcc5c0fc5e7c10312229b59061228074f93683fe2261",
                ),
        )

    val TOTAL = PARTS.sumOf { it.second.size }
}
