package io.github.chenlongapps.modelatlas.ui.debug

import androidx.compose.runtime.Composable
import io.github.chenlongapps.modelatlas.ui.settings.SettingsActionEntry

/** Release 不包含调试入口、页面、ViewModel 或专用资源。 */
internal object DebugFeature {
    val settingsEntry: SettingsActionEntry? = null

    /** Release 不显示构建标签。 */
    @Composable
    fun TitleBadge() = Unit

    @Composable
    fun Content(
        isVisible: Boolean,
        onBack: () -> Unit,
        onOpenDatabase: () -> Unit,
        onOpenComponents: () -> Unit,
    ) = Unit

    @Composable
    fun DatabaseContent(onClose: () -> Unit) = Unit

    @Composable
    fun ComponentsContent(onClose: () -> Unit) = Unit
}
