package app.kept.memory

import app.kept.retrieval.GemmaEmbedder
import io.github.pramodthe.relatememory.providers.Embedder
import io.github.pramodthe.relatememory.providers.LLMException

/**
 * Kept's EmbeddingGemma (on the phone, 256 numbers per text) as the memory library's embedder.
 *
 * A memory file is tied to this embedder's [name] and size. Every text is embedded as a document, also a question:
 * the library has one method for both, while EmbeddingGemma has a separate prompt for questions.
 *
 * @param gemma Kept's embedder; its model file must be on the phone (downloaded at onboarding).
 */
class GemmaMemoryEmbedder(private val gemma: GemmaEmbedder) : Embedder {
    /** "embeddinggemma-300m@256". */
    override val name: String = gemma.modelId

    /** Returns 256. */
    override suspend fun dimensions(): Int = gemma.dims

    /**
     * Returns the vectors of [texts], e.g. listOf("I live in Hove"), in the same order, each of length 1. Empty in,
     * empty out.
     *
     * @throws LLMException If the embedding model is not on the phone yet.
     */
    override suspend fun embedMany(texts: List<String>): List<List<Double>> {
        if (texts.isEmpty()) return emptyList()
        if (!gemma.isAvailable()) throw LLMException("EmbeddingGemma is not on this phone yet")
        return texts.map { t -> gemma.embedDocument(t.ifBlank { " " }).map { it.toDouble() } }
    }
}
