package dev.jdtech.jellyfin.presentation.settings.components

import android.app.LocaleConfig
import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.LocaleList
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.settings.presentation.models.Preference
import java.util.Locale

@Composable
fun SettingsAppLanguageCard(preference: Preference, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current

    val currentValue = remember { configuration.locales.get(0).displayName }
    var showList by rememberSaveable { mutableStateOf(false) }

    SettingsBaseCard(
        preference = preference,
        onClick = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // The app's own list (#1275). Android's page is the fallback for a build whose
                // locale config cannot be read.
                if (appLocales(context).isEmpty()) {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_APP_LOCALE_SETTINGS,
                            "package:${context.packageName}".toUri(),
                        ),
                    )
                } else {
                    showList = true
                }
            }
        },
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(MaterialTheme.spacings.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (preference.iconDrawableId != null) {
                Icon(
                    painter = painterResource(preference.iconDrawableId!!),
                    contentDescription = null,
                )
                Spacer(modifier = Modifier.width(MaterialTheme.spacings.default))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(preference.nameStringResource),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(MaterialTheme.spacings.extraSmall))
                Text(text = currentValue, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }

    if (showList && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val localeManager = remember { context.getSystemService(LocaleManager::class.java) }
        val options = remember { appLanguageOptions(appLocales(context)) }
        val current = remember { localeManager.applicationLocales.firstOrNull() }
        val selected = remember(options) { current?.let { selectedAppLanguage(options, it) } }
        SettingsAppLanguageDialog(
            options = options,
            selected = selected,
            followsSystem = current == null,
            onSelect = { locale ->
                showList = false
                // The system recreates the activity in the new language.
                localeManager.applicationLocales =
                    if (locale == null) LocaleList.getEmptyLocaleList() else LocaleList(locale)
            },
            onDismissRequest = { showList = false },
        )
    }
}

/** The locales of the manifest's `localeConfig` (`locales_config.xml`); empty when unreadable. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun appLocales(context: Context): List<Locale> {
    val locales = LocaleConfig(context).supportedLocales ?: return emptyList()
    return List(locales.size()) { locales.get(it) }
}

private fun LocaleList.firstOrNull(): Locale? = if (isEmpty) null else get(0)
