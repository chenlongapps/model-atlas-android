package io.github.chenlongapps.modelatlas.ui.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AtlasDescriptionTest {
    @Test fun prefersTheLanguageOfTheUi() {
        assertEquals("中文介绍", atlasDescription("Original description", "中文介绍", "zh-Hans"))
        assertEquals("Original description", atlasDescription("Original description", "中文介绍", "en"))
    }

    @Test fun usesAvailableSourceTextAndTreatsBlanksAsMissing() {
        assertEquals("Original description", atlasDescription("Original description", "  ", "zh-Hans"))
        assertEquals("中文介绍", atlasDescription(null, "中文介绍", "en"))
        assertNull(atlasDescription(" ", null, "en"))
    }
}
