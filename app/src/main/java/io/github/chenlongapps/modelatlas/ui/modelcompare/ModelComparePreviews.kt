package io.github.chenlongapps.modelatlas.ui.modelcompare

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.preview.AtlasComponentPreview
import io.github.chenlongapps.modelatlas.ui.preview.AtlasPreviewTheme
import io.github.chenlongapps.modelatlas.ui.preview.AtlasScreenPreview
import io.github.chenlongapps.modelatlas.ui.preview.AtlasScreenStatePreview
import io.github.chenlongapps.modelatlas.ui.preview.ModelPreviewData

@AtlasScreenPreview
@Preview(name = "Wide", widthDp = 840, heightDp = 900)
@Composable
private fun ModelComparisonPreview() = AtlasPreviewTheme {
    ModelCompareScreen(ModelCompareUiState(
        first = CompareModelState(ModelPreviewData.detail.id, CompareReadStatus.CONTENT, ModelPreviewData.detail),
        second = CompareModelState(ModelPreviewData.otherDetail.id, CompareReadStatus.CONTENT, ModelPreviewData.otherDetail),
    ))
}

@AtlasScreenStatePreview
@Composable
private fun ModelComparisonUnselectedPreview() = AtlasPreviewTheme {
    ModelCompareScreen(ModelCompareUiState())
}

@Preview(name = "Narrow · large font", widthDp = 320, heightDp = 520, fontScale = 2f)
@Composable
private fun ModelComparisonOneSelectionPreview() = AtlasPreviewTheme {
    ModelCompareScreen(ModelCompareUiState(
        first = CompareModelState(ModelPreviewData.detail.id, CompareReadStatus.CONTENT, ModelPreviewData.detail),
    ))
}

@AtlasComponentPreview
@Composable
private fun ComparePriceInfoDialogPreview() = AtlasPreviewTheme {
    CompareInfoDialog(R.string.compare_price_info, onDismiss = {}) {
        Text(stringResource(R.string.compare_price_conditions))
    }
}
