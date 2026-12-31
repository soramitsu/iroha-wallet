package org.sora.irohawallet.design

import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.sora.irohawallet.TestResources
import org.sora.irohawallet.text

class KamonTest {
    @Test
    fun `an ID gets the crest that every other app draws`() {
        val vectors = TestResources.vectors("kamon-vectors").map { it.jsonObject }
        assertEquals(true, vectors.size >= 10)
        vectors.forEach { vector ->
            val id = vector.text("id")
            val crest = Kamon.of(id)
            assertEquals("tone of $id", vector.text("tone"), crest.tone.name.lowercase())
            assertEquals("petals of $id", vector.text("petals").toInt(), crest.petals)
            assertEquals("shape of $id", vector.text("shape"), crest.shape)
            assertEquals("center of $id", vector.text("center"), crest.center)
            assertEquals("frame of $id", vector.text("frame"), crest.frame)
        }
    }
}
