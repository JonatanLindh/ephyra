package dev.jdtech.jellyfin.domain.catalog.model

import kotlin.test.Test
import kotlin.test.assertEquals

class PosterSizeTest {

    @Test
    fun `every stored value round-trips through fromStored`() {
        for (size in PosterSize.entries) {
            assertEquals(size, PosterSize.fromStored(size.storedValue))
        }
    }

    @Test
    fun `nothing stored is medium`() {
        assertEquals(PosterSize.MEDIUM, PosterSize.fromStored(null))
    }

    @Test
    fun `an unknown or enum name value is medium`() {
        assertEquals(PosterSize.MEDIUM, PosterSize.fromStored("large"))
        assertEquals(PosterSize.MEDIUM, PosterSize.fromStored("SMALL"))
        assertEquals(PosterSize.MEDIUM, PosterSize.fromStored(""))
    }
}
