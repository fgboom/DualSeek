package com.dualseek.app.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dualseek.app.R
import com.dualseek.app.ui.components.AppPage
import com.dualseek.app.ui.components.PageContent
import com.dualseek.app.ui.components.PanelShape
import com.dualseek.app.ui.components.formFieldColors

@Composable
internal fun <T : Any> JsonImportPage(
    @StringRes title: Int,
    @StringRes hint: Int,
    @StringRes inputLabel: Int,
    template: String,
    @StringRes templateFields: Int,
    parse: (String) -> T,
    onBack: () -> Unit,
    onImport: (T) -> Unit,
) {
    var source by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<JsonImportException?>(null) }
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    val copyLabel = stringResource(R.string.json_import_copy_template)
    val copiedTemplate = documentedJsonTemplate(template, stringResource(templateFields))
    AppPage(
        title = stringResource(title),
        onBack = onBack,
        onSave = {
            val imported = try {
                parse(source)
            } catch (exception: JsonImportException) {
                error = exception
                null
            }
            if (imported != null) onImport(imported)
        },
        saveEnabled = source.isNotBlank(),
        actionLabel = R.string.action_import,
    ) {
        PageContent {
            Column {
                Text(
                    text = stringResource(hint),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                OutlinedButton(
                    onClick = { clipboard?.setPrimaryClip(ClipData.newPlainText(copyLabel, copiedTemplate)) },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                ) { Text(copyLabel) }
            }
            val problem = error
            TextField(
                value = source,
                onValueChange = {
                    source = it
                    error = null
                },
                label = { Text(stringResource(inputLabel)) },
                minLines = 7,
                maxLines = 14,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                isError = problem != null,
                supportingText = problem?.let {
                    {
                        val position = it.position
                        Text(if (position == null) stringResource(it.messageRes) else stringResource(it.messageRes, position))
                    }
                },
                shape = PanelShape,
                colors = formFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
