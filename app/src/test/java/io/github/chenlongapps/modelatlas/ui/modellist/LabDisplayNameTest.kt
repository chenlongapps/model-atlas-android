package io.github.chenlongapps.modelatlas.ui.modellist

import io.github.chenlongapps.modelatlas.data.model.FavoriteIdentity
import io.github.chenlongapps.modelatlas.data.model.FavoriteModel
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class LabDisplayNameTest {
    @Test fun displayAndSearchUseCurrentBrandWhileSelectionKeepsRawId() {
        val model = ModelSummary("old-id/m", "Model", labDisplayName = "New & Co.")
        assertEquals("New & Co.", model.labLabel)
        for (search in listOf("old-ID", "new & CO.", "old-id new Model")) {
            assertEquals(listOf(model), filterModels(listOf(model), ModelListQuery(search = search)))
        }
        assertEquals("openai", ModelSummary("openai/m", "M").labLabel)
        assertEquals("old-id", model.copy(labDisplayName = "  ").labLabel)
        val saved = FavoriteModel(FavoriteIdentity(model.id, model.name, model.lab, model.labDisplayName), 1, null)
        val query = ModelListQuery(search = "new co.", labs = setOf("old-id"))
        assertEquals(saved, catalogEntries(emptyList(), listOf(saved), query).single().favorite)
    }

    @Test fun sharedNameKeepsSeparateFilterOptionsAndCounts() {
        val models = listOf("runway", "runwayml").map { ModelSummary("$it/m", "M", labDisplayName = "Runway") }
        assertEquals(mapOf("runway" to "Runway", "runwayml" to "Runway"), labNamesById(models))
        assertEquals(mapOf("runway" to 1, "runwayml" to 1), countModelsByLab(models))
        assertEquals(listOf(models.last()), filterModels(models, ModelListQuery(labs = setOf("runwayml"))))
    }
}
