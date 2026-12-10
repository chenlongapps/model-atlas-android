package io.github.chenlongapps.modelatlas.ui.settings

import android.app.LocaleManager
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.theme.Layout
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import java.util.Locale

internal enum class AppLanguage(val tag: String, @param:StringRes val label: Int) {
    System("", R.string.language_system),
    SimplifiedChinese("zh-Hans", R.string.language_simplified_chinese),
    English("en", R.string.language_english),
}

@Stable
internal class AppLanguagePreference(private val manager: LocaleManager?) {
    var selected by mutableStateOf(read())
        private set

    fun refresh() {
        selected = read()
    }

    fun select(language: AppLanguage) {
        if (language == selected) return
        manager?.applicationLocales = LocaleList.forLanguageTags(language.tag)
        refresh()
    }

    private fun read(): AppLanguage {
        val locale = manager?.applicationLocales?.get(0) ?: return AppLanguage.System
        return AppLanguage.entries.firstOrNull { option ->
            option.tag.isNotEmpty() && LocaleList.matchesLanguageAndScript(Locale.forLanguageTag(option.tag), locale)
        } ?: AppLanguage.System
    }
}

@Composable
internal fun rememberAppLanguagePreference(): AppLanguagePreference {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val preference = remember(context, configuration) {
        AppLanguagePreference(context.getSystemService(LocaleManager::class.java))
    }
    // A system setting can change the explicit preference without changing the effective locale.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { preference.refresh() }
    return preference
}

@Composable
internal fun LanguageScreen(
    selected: AppLanguage,
    onSelect: (AppLanguage) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        modifier = Modifier.testTag("language-screen"),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth().padding(Layout.SubpageHeaderPadding),
                horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.navigate_back))
                }
                Text(
                    stringResource(R.string.language_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() },
                )
            }
            Surface(
                modifier = Modifier.padding(horizontal = Spacing.PageGutter).fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                LazyColumn(
                    modifier = Modifier.selectableGroup(),
                    contentPadding = PaddingValues(vertical = Spacing.Small),
                ) {
                    items(AppLanguage.entries, key = { it.name }) { language ->
                        val isSelected = language == selected
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .testTag("language-option-${language.name}")
                                .selectable(isSelected, role = Role.RadioButton, onClick = { onSelect(language) })
                                .heightIn(min = Dimensions.ControlMinHeight)
                                .padding(horizontal = Spacing.RoomyCardPadding, vertical = Spacing.Small),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.SectionGap),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = isSelected, onClick = null)
                            Text(stringResource(language.label), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
    }
}
