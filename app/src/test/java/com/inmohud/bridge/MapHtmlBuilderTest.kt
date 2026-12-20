package com.inmohud.bridge

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapHtmlBuilderTest {

    private val template = "<script>window.__INMO_CFG__ = ${MapHtmlBuilder.CONFIG_PLACEHOLDER};</script>"

    private fun extractCfg(html: String): JSONObject {
        val start = html.indexOf("= ") + 2
        val end = html.lastIndexOf(";</script>")
        return JSONObject(html.substring(start, end))
    }

    @Test
    fun injectsKeyAsJson() {
        val html = MapHtmlBuilder.inject(template, "  abc123  ")
        assertFalse(html.contains(MapHtmlBuilder.CONFIG_PLACEHOLDER))
        assertEquals("abc123", extractCfg(html).getString("kakaoKey"))
    }

    @Test
    fun emptyKeyTriggersFallbackConfig() {
        val html = MapHtmlBuilder.inject(template, "")
        assertEquals("", extractCfg(html).getString("kakaoKey"))
    }

    @Test
    fun hostileKeyCannotBreakOutOfScript() {
        val evil = "x\"</script><script>alert(1)</script>"
        val html = MapHtmlBuilder.inject(template, evil)
        // 템플릿 자체의 </script> 하나만 남아야 함
        assertEquals(1, Regex("</script>").findAll(html).count())
        assertEquals(evil, extractCfg(html).getString("kakaoKey"))
    }

    @Test
    fun baseUrlIsGithubPagesOrigin() {
        assertEquals("https://njh0717-dotcom.github.io/", MapHtmlBuilder.BASE_URL)
        assertTrue(MapHtmlBuilder.CONFIG_PLACEHOLDER.startsWith("/*"))
    }
}
