package app.hybridreading

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Local protection controls for the actual document host; it never includes a browsing URL. */
@Composable
internal fun SiteProtectionDialog(
    host: String,
    onDismiss: () -> Unit,
    onReload: () -> Unit,
) {
    val context = LocalContext.current
    val revision = AdBlockSiteStore.revision
    val policy = remember(host, revision) { AdBlockSiteStore.policy(host) }
    val temporary = remember(host, revision) { AdBlockSiteStore.isTemporary(host) }
    val journalRevision = AdBlock.journalRevision
    val count = remember(host, journalRevision) { AdBlock.siteBlocked(host) }
    val recent = remember(host, journalRevision) { AdBlock.recentBlocked(host).take(12) }
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.9f).dp

    fun reloadAndClose() {
        onReload()
        onDismiss()
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(0.94f).heightIn(max = maxHeight),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column {
                Text(
                    "Защита сайта",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 12.dp),
                )
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ProtectionSection(R.drawable.ic_shield, host)
                    Text(
                        "Настройки действуют для этого домена и его www-адреса. Остальные сайты не меняются.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    ProtectionToggle("Блокировать сетевую рекламу и трекеры", policy.network) {
                        AdBlockSiteStore.setPolicy(context, host, policy.copy(network = it))
                    }
                    ProtectionToggle("Скрывать рекламные блоки", policy.cosmetic) {
                        AdBlockSiteStore.setPolicy(context, host, policy.copy(cosmetic = it))
                    }
                    if (!AdBlock.enabled || !AdBlock.cosmetic) {
                        Text(
                            "Глобальные настройки имеют приоритет: часть защиты выключена в настройках приложения.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (temporary) {
                        Text("Защита временно выключена до ухода с этого сайта.")
                    }
                    Text(
                        "Галочки сохраняются для сайта. Скрытие меняется сразу; для повторной загрузки ресурсов " +
                            "используйте перезагрузку.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    AdBlock.loadError?.let { error ->
                        Text(error, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { AdBlock.prepare(context) }) { Text("Повторить загрузку правил") }
                    }
                    HorizontalDivider()
                    ProtectionSection(R.drawable.ic_settings, "Действия")
                    AccentButton(
                        onClick = {
                            AdBlockSiteStore.setPolicy(context, host, AdBlockSiteStore.Policy(false, false))
                            reloadAndClose()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Отключить на этом сайте и перезагрузить") }
                    TextButton(
                        onClick = {
                            AdBlockSiteStore.disableTemporarily(host)
                            reloadAndClose()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Отключить до ухода с сайта") }
                    TextButton(onClick = { reloadAndClose() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Перезагрузить страницу")
                    }
                    TextButton(
                        onClick = {
                            AdBlockSiteStore.reset(context, host)
                            reloadAndClose()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Вернуть настройки по умолчанию") }
                    HorizontalDivider()
                    ProtectionSection(R.drawable.ic_history, "Журнал блокировок")
                    Text("За этот запуск заблокировано запросов на сайте: $count")
                    Text(
                        "Журнал хранится только в памяти: до 100 последних запросов для всех сайтов. " +
                            "В нём только домены и типы, без адресов страниц и параметров.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (recent.isEmpty()) Text("Для этого сайта пока нет записей.")
                    recent.forEach { entry ->
                        Text(
                            entry.blockedHost + (entry.resourceType?.let { " · $it" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) { Text("Закрыть") }
                }
            }
        }
    }
}

@Composable
private fun ProtectionSection(
    icon: Int,
    title: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ProtectionToggle(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(label, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
    }
}
