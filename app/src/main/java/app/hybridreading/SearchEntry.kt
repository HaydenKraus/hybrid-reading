package app.hybridreading

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

@Composable
internal fun SearchEntry(
    value: String,
    onValueChange: (String) -> Unit,
    onBrowse: (String) -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    var error by remember(value) { mutableStateOf(false) }

    fun submit() {
        if (value.isBlank()) return
        val target = SearchAddress.resolve(value)
        if (target == null) {
            error = true
        } else {
            keyboard?.hide()
            onBrowse(target)
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text("Поиск или адрес") },
            supportingText = {
                Text(
                    if (error) {
                        "Введите запрос или ссылку http/https."
                    } else {
                        "Найти среди сайтов или открыть в интернете"
                    },
                )
            },
            isError = error,
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { submit() }),
            modifier = Modifier.fillMaxWidth(),
        )
        AccentButton(onClick = { submit() }, modifier = Modifier.fillMaxWidth()) {
            Text("Открыть", style = MaterialTheme.typography.labelLarge)
        }
    }
}
