package dev.jdtech.jellyfin.presentation.settings.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import dev.jdtech.jellyfin.presentation.components.BaseDialog
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.settings.R as SettingsR
import java.util.Locale

/**
 * The app's own language list: "System default", then every language of `locales_config.xml` in its
 * own name. [onSelect] gets null for the system's language. [selected] is null both when the app
 * follows the system and when it is set to a language the list lacks; only [followsSystem] marks
 * the first row, so that row still works in the second case.
 */
@Composable
fun SettingsAppLanguageDialog(
    options: List<AppLanguageOption>,
    selected: AppLanguageOption?,
    followsSystem: Boolean,
    onSelect: (Locale?) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val lazyListState = rememberLazyListState()

    BaseDialog(
        title = stringResource(SettingsR.string.app_language),
        onDismiss = onDismissRequest,
    ) {
        if (lazyListState.canScrollBackward) {
            HorizontalDivider()
        }

        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            state = lazyListState,
            contentPadding = PaddingValues(bottom = MaterialTheme.spacings.default),
        ) {
            item(key = "system") {
                AppLanguageRow(
                    name = stringResource(SettingsR.string.subtitle_font_default),
                    isSelected = followsSystem,
                    onSelect = { onSelect(null) },
                )
            }
            items(items = options, key = { it.locale.toLanguageTag() }) { option ->
                AppLanguageRow(
                    name = option.name,
                    isSelected = option == selected,
                    onSelect = { onSelect(option.locale) },
                )
            }
        }
    }
}

@Composable
private fun AppLanguageRow(name: String, isSelected: Boolean, onSelect: () -> Unit) {
    // Choosing the language the app already has would recreate the activity for nothing.
    val select = { if (!isSelected) onSelect() }

    Row(
        modifier =
            Modifier.fillMaxWidth()
                .clickable(onClick = select)
                .padding(horizontal = MaterialTheme.spacings.default),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = isSelected, onClick = select)
        Spacer(modifier = Modifier.width(MaterialTheme.spacings.medium))
        Text(text = name, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Preview
@Composable
private fun SettingsAppLanguageDialogPreview() {
    val options =
        appLanguageOptions(listOf("en", "eo", "nl", "ja", "ar").map(Locale::forLanguageTag))
    FindroidTheme {
        SettingsAppLanguageDialog(
            options = options,
            selected = options.first { it.locale.language == "eo" },
            followsSystem = false,
            onSelect = {},
            onDismissRequest = {},
        )
    }
}
