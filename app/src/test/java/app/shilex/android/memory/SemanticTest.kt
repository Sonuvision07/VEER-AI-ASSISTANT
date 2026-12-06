package app.shilex.android.memory

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SemanticTest {
    private fun vec(vararg head: Float) = FloatArray(Semantic.DIMS) { head.getOrElse(it) { 0f } }

    @Test fun cosineBasics() {
        assertEquals(1f, Semantic.cosine(vec(1f, 0f), vec(2f, 0f)), 1e-5f)
        assertEquals(0f, Semantic.cosine(vec(1f, 0f), vec(0f, 1f)), 1e-5f)
        assertEquals(0f, Semantic.cosine(vec(), vec(1f)), 0f)
        assertEquals(0f, Semantic.cosine(FloatArray(2), FloatArray(3)), 0f)
    }

    @Test fun vectorsSurviveSaving() {
        val v = vec(0.5f, -1.25f, 3f)
        assertArrayEquals(v, Semantic.decode(Semantic.encode(v)), 0f)
        assertNull(Semantic.decode(null))
        assertNull(Semantic.decode("not base64!!"))
        assertNull(Semantic.decode(Semantic.encode(FloatArray(5))))
    }

    @Test fun readsBatchAnswers() {
        val json = """{"embeddings":[{"values":[0.1,0.2]},{"values":[1,2]}]}"""
        val out = Semantic.parseEmbeddings(json, 2)!!
        assertEquals(0.2f, out[0][1], 1e-6f)
        assertNull(Semantic.parseEmbeddings(json, 3))
        assertNull(Semantic.parseEmbeddings("junk", 1))
    }

    @Test fun meaningFindsWhatWordsMiss() {
        val car = Searchable("a", "Car khadi hai level 3 pe", 1, vec(1f, 0f))
        val shoe = Searchable("b", "Shoe size 9", 2, vec(0f, 1f))
        val hits = Semantic.rank("gaadi kahan park ki thi", vec(0.9f, 0.1f), listOf(shoe, car))
        assertEquals(listOf("a"), hits.map { it.key })
    }

    @Test fun wordsStillWorkWithoutVectors() {
        val notes = listOf(Searchable("a", "Parked on level 3", 1, null), Searchable("b", "Shoe size 9", 2, null))
        assertEquals(listOf("a"), Semantic.rank("parked", null, notes).map { it.key })
        assertTrue(Semantic.rank("zzz", null, notes).isEmpty())
    }

    @Test fun blankQueryListsNewestFirstAndLimitHolds() {
        val items = (1..8).map { Searchable("k$it", "t$it", it.toLong(), null) }
        assertEquals(listOf("k8", "k7", "k6"), Semantic.rank("", null, items, limit = 3).map { it.key })
    }

    @Test fun sharedWordsAndMeaningCombine() {
        val a = Searchable("a", "Raj ka number", 1, vec(1f, 0f))
        val b = Searchable("b", "Raj ki shaadi 12 Dec", 2, vec(0.7f, 0.7f))
        val hits = Semantic.rank("raj number", vec(1f, 0f), listOf(b, a))
        assertEquals("a", hits.first().key)
    }

    @Test fun learnedFactsAreParsedAndCapped() {
        assertEquals(listOf("Naam Sonu", "Delhi me rehta hai"), LearnRules.parseFacts("Here: [\"Naam Sonu\", \" Delhi me rehta hai \", \"\"]"))
        assertEquals(3, LearnRules.parseFacts("[\"a\",\"b\",\"c\",\"d\"]").size)
        assertTrue(LearnRules.parseFacts("[]").isEmpty())
        assertTrue(LearnRules.parseFacts("no json").isEmpty())
        assertTrue(LearnRules.prompt(listOf("hi")).contains("- hi"))
    }

    @Test fun overlapCountsSharedWords() {
        assertEquals(2, MemoryRules.overlap("raj number", "Raj ka number hai 98"))
        assertEquals(0, MemoryRules.overlap("xyz", "Raj ka number"))
    }
}
