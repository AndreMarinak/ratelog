package org.ratelog.system

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.yaml.snakeyaml.Yaml

/**
 * Bug sweep 2026-12-28: Spring's FormContentFilter read urlencoded PUT/PATCH/DELETE bodies into memory with no size
 * limit, before sign-in and before the API's 1 MB cap. It stays off (no page or API call needs it).
 */
class FormContentFilterConfigTest {

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `the form-body filter for PUT, PATCH and DELETE is switched off`() {
        val yaml = javaClass.getResourceAsStream("/application.yml").use { Yaml().loadAll(it).first() } as Map<String, Any?>
        val spring = yaml["spring"] as Map<String, Any?>
        val mvc = spring["mvc"] as Map<String, Any?>
        val filter = (mvc["formcontent"] as Map<String, Any?>)["filter"] as Map<String, Any?>

        assertEquals(false, filter["enabled"])
    }
}
