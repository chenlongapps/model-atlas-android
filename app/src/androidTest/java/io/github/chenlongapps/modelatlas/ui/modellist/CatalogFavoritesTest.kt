package io.github.chenlongapps.modelatlas.ui.modellist

import android.content.res.Configuration
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.data.model.FavoriteIdentity
import io.github.chenlongapps.modelatlas.data.model.FavoriteModel
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.ui.favorites.FavoritesUiState
import io.github.chenlongapps.modelatlas.ui.favorites.FavoriteRemovalTransition
import io.github.chenlongapps.modelatlas.ui.favorites.LocalFavoriteRemovalTransition
import io.github.chenlongapps.modelatlas.ui.ModelAtlasScaffold
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CatalogFavoritesTest {
    @get:Rule val compose = createComposeRule()
    private val a = ModelSummary("lab/a", "Alpha")
    private val b = ModelSummary("lab/b", "Beta")
    private val saved = FavoriteModel(FavoriteIdentity(b.id, b.name, b.lab), 1, b)
    private val missing = FavoriteModel(FavoriteIdentity("old/gone", "Historical", "old"), 2, null)

    @Test fun favoritePlacementPassesThroughIntermediateBounds() {
        val favorites = mutableStateOf(FavoritesUiState(false))
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelListScreen(ModelListUiState(listOf(a, b), isLoading = false), favoritesState = favorites.value)
            }
        }
        val card = compose.onNodeWithTag("model:lab/b")
        val start = card.getUnclippedBoundsInRoot().top
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { favorites.value = FavoritesUiState(false, listOf(saved)) }
        compose.mainClock.advanceTimeBy(96)
        val moving = card.getUnclippedBoundsInRoot().top
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        val end = card.getUnclippedBoundsInRoot().top
        assertTrue("start=$start moving=$moving end=$end", end < moving && moving < start)
    }

    @Test fun favoritingFirstVisibleRowDoesNotFollowItToTheTop() {
        val rows = List(40) { ModelSummary("lab/$it", "Model $it") }
        val favorites = mutableStateOf(FavoritesUiState(false))
        lateinit var list: LazyListState
        compose.setContent {
            list = rememberLazyListState()
            ModelAtlasTheme(dynamicColor = false) {
                ModelListScreen(ModelListUiState(rows, isLoading = false), listState = list, favoritesState = favorites.value)
            }
        }
        compose.onNodeWithTag("model-list").performScrollToIndex(22)
        compose.runOnIdle {
            val model = rows[20]
            assertEquals("model:lab/20", list.layoutInfo.visibleItemsInfo.first { it.index == 22 }.key)
            favorites.value = FavoritesUiState(false, listOf(FavoriteModel(
                FavoriteIdentity(model.id, model.name, model.lab), 1, model)))
        }
        compose.runOnIdle { assertEquals(22, list.firstVisibleItemIndex) }
        compose.onNodeWithTag("model:lab/21").assertIsDisplayed()
    }

    @Test fun interruptedReorderKeepsOneCardAndSettlesOnLatestSnapshot() {
        val favorites = mutableStateOf(FavoritesUiState(false))
        val rows = mutableStateOf(listOf(a, b))
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelListScreen(ModelListUiState(rows.value, isLoading = false), favoritesState = favorites.value)
            }
        }
        compose.onNodeWithTag("model-list").performScrollToNode(hasTestTag("model:lab/b"))
        compose.mainClock.autoAdvance = false
        repeat(5) { i ->
            compose.runOnIdle {
                favorites.value = FavoritesUiState(false, if (i % 2 == 0) listOf(saved) else emptyList())
                if (i == 2) rows.value = listOf(a, b.copy(name = "Updated"))
            }
            compose.mainClock.advanceTimeBy(64)
            compose.onNodeWithTag("model:lab/b").assertExists()
        }
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Updated").assertExists()
        compose.onNodeWithTag("model-favorite:lab/b", useUnmergedTree = true).assertExists()
        compose.runOnIdle { rows.value = listOf(a) }
        compose.onNodeWithTag("favorite-unavailable:lab/b").assertExists()
        compose.onNodeWithTag("model:lab/b").assertDoesNotExist()
        compose.runOnIdle { favorites.value = FavoritesUiState(false) }
        compose.onNodeWithTag("favorite-unavailable:lab/b").assertDoesNotExist()
    }

    @Test fun favoriteMovesFirstAndUnavailableRemainsAccessible() {
        val favorites = mutableStateOf(FavoritesUiState(false, listOf(saved, missing)))
        var opened = ""
        lateinit var listState: LazyListState
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                listState = rememberLazyListState()
                ModelListScreen(ModelListUiState(models = listOf(a, b), isLoading = false),
                    favoritesState = favorites.value, onModelClick = { opened = it }, listState = listState)
            }
        }
        compose.onNodeWithTag("model-list").performScrollToNode(hasTestTag("model:lab/b"))
        compose.onNodeWithTag("model-favorite:lab/b", useUnmergedTree = true).assertExists()
        val savedIndex = compose.runOnIdle { listState.layoutInfo.visibleItemsInfo.single { it.key == "model:lab/b" }.index }
        compose.onNodeWithTag("model-list").performScrollToNode(hasTestTag("favorite-unavailable:old/gone"))
        val missingIndex = compose.runOnIdle { listState.layoutInfo.visibleItemsInfo.single { it.key == "model:old/gone" }.index }
        compose.onNodeWithTag("favorite-unavailable:old/gone").performClick()
        compose.runOnIdle { assertEquals("old/gone", opened) }
        compose.onNodeWithTag("model-list").performScrollToNode(hasTestTag("model:lab/a"))
        val ordinaryIndex = compose.runOnIdle { listState.layoutInfo.visibleItemsInfo.single { it.key == "model:lab/a" }.index }
        assertTrue(savedIndex < missingIndex && missingIndex < ordinaryIndex)
    }

    @Test fun backgroundFavoriteProjectionKeepsSnapshotIdentityUntilExplicitCatalogPublication() {
        val models = mutableStateOf(listOf(a, b))
        val favorites = mutableStateOf(FavoritesUiState(false, listOf(saved, missing)))
        compose.setContent { ModelAtlasTheme(dynamicColor = false) {
            ModelListScreen(ModelListUiState(models = models.value, isLoading = false), favoritesState = favorites.value)
        } }
        compose.runOnIdle {
            favorites.value = FavoritesUiState(false, listOf(
                saved.copy(identity = saved.identity.copy(name = "Renamed Beta"), model = null),
                missing.copy(identity = missing.identity.copy(name = "Recovered"), model = ModelSummary("old/gone", "Recovered")),
            ))
        }
        compose.onNodeWithTag("model:lab/b").assertExists()
        compose.onNodeWithTag("favorite-unavailable:lab/b").assertDoesNotExist()
        compose.onNodeWithTag("model-list").performScrollToNode(hasTestTag("favorite-unavailable:old/gone"))
        compose.onNodeWithText("Historical").assertIsDisplayed()
        compose.onNodeWithText("Recovered").assertDoesNotExist()
        // 用户取消收藏仍即时生效，不必等待目录发布。
        compose.runOnIdle { favorites.value = favorites.value.copy(favorites = favorites.value.favorites.take(1)) }
        compose.onNodeWithTag("favorite-unavailable:old/gone").assertDoesNotExist()
        // 模拟主动刷新发布新目录，才将 b 变成下架历史记录。
        compose.runOnIdle { models.value = listOf(a) }
        compose.onNodeWithTag("model-list").performScrollToNode(hasTestTag("favorite-unavailable:lab/b"))
        compose.onNodeWithText("Renamed Beta").assertIsDisplayed()
        compose.onNodeWithTag("model:lab/b").assertDoesNotExist()
    }

    @Test fun readFailureKeepsCatalogAndRetryCanRestoreFavorites() {
        val favorites = mutableStateOf(FavoritesUiState(isLoading = false, hasError = true))
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelListScreen(ModelListUiState(models = listOf(a), isLoading = false),
                    favoritesState = favorites.value, onRetryFavorites = { favorites.value = FavoritesUiState(false) })
            }
        }
        compose.onNodeWithText("无法读取收藏列表，请重试。").assertIsDisplayed()
        compose.onNodeWithText("重试").performClick()
        compose.onNodeWithText("无法读取收藏列表，请重试。").assertDoesNotExist()
        compose.onNodeWithTag("model:lab/a").assertExists()
    }

    @Test fun sharedDatabaseFailureKeepsNavigationAndOffersOneRetryForBothReads() {
        val catalog = mutableStateOf(databaseFailedCatalog)
        val favorites = mutableStateOf(databaseFailedFavorites)
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelAtlasScaffold { padding, listState, open ->
                    ModelListScreen(
                        uiState = catalog.value,
                        favoritesState = favorites.value,
                        bottomOverlayPadding = padding,
                        listState = listState,
                        onModelClick = open,
                        onRetry = { catalog.value = ModelListUiState(listOf(a, b), isLoading = false) },
                        onRetryFavorites = { favorites.value = FavoritesUiState(false, listOf(saved)) },
                    )
                }
            }
        }

        compose.onNodeWithTag("catalog-header").assertIsDisplayed()
        compose.onNodeWithTag("nav-models").assertIsDisplayed()
        compose.onNodeWithText(text(R.string.model_list_database_error_title)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.model_list_database_error_message)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.model_list_database_error_data_loss)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.favorites_read_error)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.model_list_storage_error)).assertDoesNotExist()
        compose.onAllNodesWithText(text(R.string.model_list_database_error_retry)).assertCountEquals(1)
        compose.onNodeWithText(text(R.string.model_list_database_error_retry)).performClick()

        compose.onNodeWithText(text(R.string.model_list_database_error_title)).assertDoesNotExist()
        compose.onNodeWithTag("model-favorite:lab/b", useUnmergedTree = true).assertExists()
    }

    @Test fun networkAndIndependentReadFailuresKeepTheirOwnMessages() {
        val catalog = mutableStateOf(databaseFailedCatalog.copy(error = ModelListError.NETWORK, hasDatabaseError = false))
        val favorites = mutableStateOf(databaseFailedFavorites)
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelListScreen(uiState = catalog.value, favoritesState = favorites.value)
            }
        }

        compose.onNodeWithText(text(R.string.model_list_database_error_title)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.favorites_read_error)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.model_list_network_error)).assertIsDisplayed()

        compose.runOnIdle {
            catalog.value = databaseFailedCatalog
            favorites.value = favorites.value.copy(hasDatabaseError = false)
        }
        compose.onNodeWithText(text(R.string.model_list_database_error_title)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.favorites_read_error)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.model_list_storage_error)).assertIsDisplayed()
    }

    @Test fun largeEnglishDatabaseErrorCanScrollToRetryOnAShortDarkScreen() {
        var retries = 0
        compose.setContent {
            val context = LocalContext.current
            val configuration = Configuration(LocalConfiguration.current).apply { setLocale(Locale.ENGLISH) }
            val english = context.createConfigurationContext(configuration)
            CompositionLocalProvider(
                LocalContext provides english,
                LocalConfiguration provides configuration,
                LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f),
            ) {
                ModelAtlasTheme(darkTheme = true, dynamicColor = false) {
                    ModelListScreen(
                        uiState = databaseFailedCatalog,
                        favoritesState = databaseFailedFavorites,
                        modifier = Modifier.size(320.dp, 360.dp),
                        windowInsets = WindowInsets(0),
                        bottomOverlayPadding = 64.dp,
                        onRetry = { retries++ },
                    )
                }
            }
        }

        compose.onNodeWithText("Local data error").assertExists()
        val retry = compose.onNodeWithText("Retry")
        retry.assertIsNotDisplayed()
        compose.onNodeWithText("Clearing app data or reinstalling the app may delete your local favorites, chat history, and settings.")
            .performScrollTo().assertIsDisplayed()
        retry.performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithTag("catalog-header").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test fun detailReturnPinsSourceWhileFavoriteChangesThenReorders() {
        val favorites = mutableStateOf(FavoritesUiState(false))
        lateinit var transition: FavoriteRemovalTransition
        compose.setContent {
            ModelAtlasTheme(dynamicColor = false) {
                ModelAtlasScaffold(detailContent = { _, back ->
                    Button(onClick = { favorites.value = FavoritesUiState(false, listOf(saved)); back() }) {
                        Text("收藏并返回")
                    }
                }) { padding, listState, open ->
                    transition = LocalFavoriteRemovalTransition.current!!
                    ModelListScreen(ModelListUiState(models = listOf(a, b), isLoading = false),
                        bottomOverlayPadding = padding, listState = listState, onModelClick = open,
                        favoritesState = favorites.value)
                }
            }
        }
        compose.onNodeWithTag("model-list").performScrollToNode(hasTestTag("model:lab/b"))
        compose.onNodeWithTag("model:lab/b").performClick()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("收藏并返回").performClick()
        compose.mainClock.advanceTimeBy(100)
        compose.runOnIdle { assertEquals("lab/b", transition.pinnedId) }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.runOnIdle { assertNull(transition.pinnedId) }
        compose.onNodeWithTag("model-list").performScrollToNode(hasTestTag("model:lab/b"))
        compose.onNodeWithTag("model-favorite:lab/b", useUnmergedTree = true).assertExists()
    }

    private fun text(id: Int): String = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private val databaseFailedCatalog = ModelListUiState(
        isLoading = false,
        error = ModelListError.STORAGE,
        hasDatabaseError = true,
    )
    private val databaseFailedFavorites = FavoritesUiState(isLoading = false, hasError = true, hasDatabaseError = true)
}
