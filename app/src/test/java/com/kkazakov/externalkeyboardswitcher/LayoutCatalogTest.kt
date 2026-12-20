package com.kkazakov.externalkeyboardswitcher

import com.kkazakov.externalkeyboardswitcher.data.LayoutCatalog
import org.junit.Assert.assertEquals
import org.junit.Test

class LayoutCatalogTest {
    @Test
    fun `status icon uses language codes for regional and variant layouts`() {
        assertEquals("en", LayoutCatalog.statusCode("en_us"))
        assertEquals("en", LayoutCatalog.statusCode("en_gb"))
        assertEquals("de", LayoutCatalog.statusCode("de_de"))
        assertEquals("fr", LayoutCatalog.statusCode("fr_fr"))
        assertEquals("ru", LayoutCatalog.statusCode("ru_ru"))
        assertEquals("uk", LayoutCatalog.statusCode("uk_ua"))
        assertEquals("bg", LayoutCatalog.statusCode("bg_bds"))
        assertEquals("bg", LayoutCatalog.statusCode("bg_phonetic"))
        assertEquals("en", LayoutCatalog.statusCode(null))
        assertEquals("en", LayoutCatalog.statusCode("unknown"))
    }
}
