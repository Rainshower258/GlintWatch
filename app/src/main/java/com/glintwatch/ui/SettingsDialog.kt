package com.glintwatch.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glintwatch.R
import com.glintwatch.i18n.AppLanguage
import com.glintwatch.i18n.msg

@Composable
internal fun SettingsDialog(
    selected: AppLanguage,
    onSelect: (AppLanguage) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Sh.Surface,
        shape = GlassCardShape,
        title = { Text(msg(R.string.settings), color = Sh.Text, fontSize = 20.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(msg(R.string.language), color = Sh.Accent, fontSize = 14.sp)
                Column(Modifier.selectableGroup().padding(vertical = 8.dp)) {
                    AppLanguage.entries.forEach { language ->
                        val label = when (language) {
                            AppLanguage.SYSTEM -> msg(R.string.system_default)
                            AppLanguage.CHINESE -> "简体中文"
                            AppLanguage.ENGLISH -> "English"
                        }
                        Row(
                            Modifier.fillMaxWidth().selectable(
                                selected = selected == language,
                                role = Role.RadioButton,
                                onClick = { onSelect(language) },
                            ).padding(vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected == language, onClick = null)
                            Text(label, Modifier.padding(start = 14.dp), color = Sh.Text, fontSize = 16.sp)
                        }
                    }
                }
                Text(msg(R.string.language_hint), color = Sh.Dim, fontSize = 12.sp, lineHeight = 18.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(msg(R.string.common_got_it), color = Sh.Accent) }
        },
    )
}
