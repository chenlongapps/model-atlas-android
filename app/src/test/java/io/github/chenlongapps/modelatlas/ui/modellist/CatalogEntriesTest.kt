package io.github.chenlongapps.modelatlas.ui.modellist

import io.github.chenlongapps.modelatlas.data.model.FavoriteIdentity
import io.github.chenlongapps.modelatlas.data.model.FavoriteModel
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogEntriesTest {
    private val a = ModelSummary("lab/a", "Alpha", releaseDate = "2025")
    private val b = ModelSummary("lab/b", "Beta", releaseDate = "2024")
    private val c = ModelSummary("lab/c", "Gamma", releaseDate = "2023")
    private fun favorite(model: ModelSummary) = FavoriteModel(FavoriteIdentity(model.id, model.name, model.lab), 1, model)
    private val missing = FavoriteModel(FavoriteIdentity("old/gone", "Historical", "old"), 2, null)

    private fun frame(models: List<ModelSummary>, saved: List<FavoriteModel> = emptyList(),
        query: ModelListQuery = ModelListQuery()) = CatalogFrame(CatalogFavoriteSnapshot(models),
        saved.mapTo(hashSetOf()) { it.identity.id }, query, catalogEntries(models, saved, query))

    @Test fun initialAndEqualSnapshotsDoNotImplyInsertions() {
        val rows = frame(listOf(a, b))
        assertEquals(setOf(CatalogEvent.InitialLoad), CatalogDiff(null, rows).events(a.id))
        assertEquals(setOf(CatalogEvent.NoChange), CatalogDiff(rows, frame(listOf(a, b))).events(b.id))
    }

    @Test fun searchAndFiltersDoNotRemoveOrAddModels() {
        val all = frame(listOf(a, b))
        val subset = frame(listOf(a, b), query = ModelListQuery(search = "Alpha", labs = setOf("lab")))
        val expected = setOf(CatalogEvent.QueryChanged, CatalogEvent.FilterChanged)
        assertEquals(expected, CatalogDiff(all, subset).events(b.id))
        assertEquals(expected, CatalogDiff(subset, all).events(b.id))
    }

    @Test fun savedIdentitySurvivesDelistingAndRelisting() {
        val live = frame(listOf(b), listOf(favorite(b)))
        val historical = frame(emptyList(), listOf(favorite(b).copy(model = null)))
        assertEquals(setOf(CatalogEvent.ModelRemoved, CatalogEvent.AvailabilityChanged),
            CatalogDiff(live, historical).events(b.id))
        assertEquals(setOf(CatalogEvent.ModelAdded, CatalogEvent.AvailabilityChanged),
            CatalogDiff(historical, live).events(b.id))
    }

    @Test fun simultaneousChangesKeepTheirIndependentCauses() {
        val before = frame(listOf(a, b, c))
        val after = frame(listOf(a, b.copy(name = "New")), listOf(favorite(b)))
        assertEquals(setOf(CatalogEvent.FavoriteAdded, CatalogEvent.ModelMoved, CatalogEvent.ModelUpdated),
            CatalogDiff(before, after).events(b.id))
        assertEquals(setOf(CatalogEvent.FavoriteRemoved, CatalogEvent.ModelMoved, CatalogEvent.ModelUpdated),
            CatalogDiff(after, before).events(b.id))
        assertEquals(setOf(CatalogEvent.ModelRemoved), CatalogDiff(before, after).events(c.id))
        assertEquals(setOf(CatalogEvent.ModelAdded), CatalogDiff(after, before).events(c.id))
    }

    @Test fun favoritesStableFirstAndUnavailableRemainsAccessible() {
        assertEquals(listOf("lab/b", "lab/c", "old/gone", "lab/a"),
            catalogEntries(listOf(a, b, c), listOf(favorite(c), missing, favorite(b)), ModelListQuery()).map { it.id })
    }

    @Test fun searchAndLabCanMatchHistoricalIdentityButUnknownPropertiesNeverMatch() {
        assertEquals(listOf("old/gone"), catalogEntries(listOf(a), listOf(missing),
            ModelListQuery(search = "historical old", labs = setOf("old"))).map { it.id })
        assertEquals(emptyList<String>(), catalogEntries(emptyList(), listOf(missing),
            ModelListQuery(weights = WeightFilter.UNKNOWN)).map { it.id })
        assertEquals(emptyList<String>(), catalogEntries(emptyList(), listOf(missing),
            ModelListQuery(inputModalities = setOf("text"))).map { it.id })
    }

    @Test fun freshCatalogWinsOverStaleUnavailableProjectionWithoutDuplicating() {
        val stale = FavoriteModel(FavoriteIdentity(a.id, "Old name", "lab"), 1, null)
        assertEquals(listOf(CatalogEntry(a.id, a, stale)), catalogEntries(listOf(a), listOf(stale), ModelListQuery()))
    }

    @Test fun backgroundRecoveryDoesNotRemoveHistoricalEntryOrIntroduceNewParameters() {
        val restored = missing.copy(model = ModelSummary(missing.identity.id, "Restored"))
        assertEquals(listOf(CatalogEntry(missing.identity.id, null, restored)),
            catalogEntries(emptyList(), listOf(restored), ModelListQuery()))
    }

    @Test fun backgroundRemovalDoesNotReplaceTheFrozenModelCard() {
        val removed = favorite(a).copy(model = null)
        assertEquals(listOf(CatalogEntry(a.id, a, removed)), catalogEntries(listOf(a), listOf(removed), ModelListQuery()))
    }

    @Test fun favoriteProjectionFreezesIdentityAndAvailabilityButKeepsUserChangesLive() {
        val snapshot = CatalogFavoriteSnapshot(listOf(a))
        val initial = snapshot.project(listOf(favorite(a), missing))
        val updated = snapshot.project(listOf(
            favorite(a.copy(name = "Renamed")).copy(model = null),
            missing.copy(identity = missing.identity.copy(name = "Restored"), model = b),
        ))
        assertEquals(initial, updated)
        assertEquals(listOf(missing), snapshot.project(listOf(missing)))
        assertEquals(emptyList<FavoriteModel>(), snapshot.project(emptyList()))
        val added = favorite(b)
        assertEquals(listOf(added.copy(model = null)), snapshot.project(listOf(added)))
    }
}
