package app.hybridreading

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        label = { Text(if (error) "Проверьте адрес" else "Поиск или адрес") },
        trailingIcon = {
            IconButton(onClick = { submit() }, enabled = value.isNotBlank()) {
                Icon(Icons.Filled.Search, contentDescription = "Открыть")
            }
        },
        singleLine = true,
        isError = error,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { submit() }),
    )
}
