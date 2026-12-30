@file:OptIn(ExperimentalMaterial3Api::class)

package app.hybridreading

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Reading home and its settings page share profile/update actions without recreating the WebView. */
@Composable
fun HomeScreen(
    sites: List<Site>,
    activeId: String?,
    recents: List<ReadingState.Recent>,
    versionName: String,
    onOpenSite: (Site) -> Unit,
    onContinue: (ReadingState.Recent) -> Unit,
    onAddSite: (url: String, title: String?, limitMb: Int, zoom: Int, dark: Boolean) -> String?,
    onHistory: () -> Unit,
    onMenu: () -> Unit,
    openSettings: Boolean = false,
    onSettingsOpened: () -> Unit = {},
    checkUpdatesOnOpen: Boolean = false,
    onUpdatesOpened: () -> Unit = {},
    onBrowse: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Счётчики скрытых блоков считаем один раз на список, а не в каждой карточке при рекомпозиции.
    val hiddenCounts =
        remember(sites, UiState.resumeTick) {
            sites.associate { it.id to HiddenBlocks.count(context, it.id) }
        }
    var addOpen by remember { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    val matchingSites =
        remember(sites, search) {
            val query = search.trim()
            sites.filter { it.title.contains(query, ignoreCase = true) || it.url.contains(query, ignoreCase = true) }
        }
    var message by remember { mutableStateOf<String?>(null) }
    var update by remember { mutableStateOf<UpdateChecker.Check?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var pendingRelease by remember { mutableStateOf<UpdateChecker.Release?>(null) }
    var appearanceOpen by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var menuSettingsOpen by rememberSaveable { mutableStateOf(false) }
    val readingScroll = rememberLazyListState()
    val settingsScroll = rememberLazyListState()
    BackHandler(enabled = settingsOpen) { settingsOpen = false }
    var notifyUpdates by remember(UiState.resumeTick) { mutableStateOf(UpdateMonitor.isEnabled(context)) }
    val notificationsAvailable = remember(UiState.resumeTick) { UpdateMonitor.canNotify(context) }
    val notificationPermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                UpdateMonitor.setEnabled(context, true)
                notifyUpdates = true
            } else {
                message = "Уведомления не разрешены. Ручная проверка обновлений доступна всегда."
            }
        }

    fun setUpdateNotifications(enabled: Boolean) {
        when {
            !enabled -> {
                UpdateMonitor.setEnabled(context, false)
                notifyUpdates = false
            }
            Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED -> {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            !notificationsAvailable -> {
                message = "Уведомления отключены Android. Разрешите их в системных настройках приложения."
            }
            else -> {
                UpdateMonitor.setEnabled(context, true)
                notifyUpdates = true
            }
        }
    }

    fun checkForUpdates() {
        if (busy != null) return
        busy = "Проверяем…"
        scope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    runCatching { UpdateChecker.check() }.getOrElse {
                        UpdateChecker.Check.Failed(it.message ?: "Ошибка сети")
                    }
                }
            busy = null
            update = result
        }
    }

    LaunchedEffect(checkUpdatesOnOpen) {
        if (checkUpdatesOnOpen) {
            settingsOpen = true
            onUpdatesOpened()
            checkForUpdates()
        }
    }

    LaunchedEffect(openSettings) {
        if (openSettings) {
            settingsOpen = true
            onSettingsOpened()
        }
    }

    val exportLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json"),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes = ProfileBackup.exportBytes(context)
                        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
                            ?: error("Не удалось открыть файл")
                    }
                }.onSuccess { message = "Профиль сохранён" }
                    .onFailure { message = "Экспорт не удался: ${it.message}" }
            }
        }

    val importLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val result =
                    runCatching {
                        val text =
                            withContext(Dispatchers.IO) {
                                context.contentResolver.openInputStream(uri)?.use(ProfileBackup::readProfile)
                                    ?: error("Не удалось прочитать файл")
                            }
                        ProfileBackup.restore(context, text)
                    }
                result.onSuccess { message = "Импорт: $it. Входы на сайтах нужно выполнить заново." }
                    .onFailure { message = "Импорт не удался: ${it.message}" }
            }
        }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (settingsOpen) "Настройки" else "Hybrid Reading",
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    if (settingsOpen) {
                        IconButton(onClick = { settingsOpen = false }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад к чтению")
                        }
                    }
                },
                actions = {
                    if (!settingsOpen) {
                        IconButton(onClick = { settingsOpen = true }) {
                            Icon(Icons.Filled.Settings, contentDescription = "Настройки")
                        }
                    }
                    IconButton(onClick = {
                        settingsOpen = false
                        onMenu()
                    }) {
                        Icon(Icons.Filled.Menu, contentDescription = "Сайты")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            if (!settingsOpen) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding(),
                ) {
                    Column {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(Modifier.weight(1f)) {
                                SearchEntry(search, { search = it }, onBrowse)
                            }
                            FilledTonalIconButton(onClick = { addOpen = true }) {
                                Icon(Icons.Filled.Add, contentDescription = "Добавить сайт")
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            state = if (settingsOpen) settingsScroll else readingScroll,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(if (settingsOpen) 12.dp else 6.dp),
        ) {
            if (settingsOpen) {
                item("appearance") {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = amoledCardBorder(),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SettingsHeading(Icons.Filled.Edit, "Внешний вид")
                            Text(
                                "Тема, цвета и форма кнопок.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            AccentButton(onClick = { appearanceOpen = true }, modifier = Modifier.fillMaxWidth()) {
                                Text("Редактировать внешний вид")
                            }
                        }
                    }
                }

                item("menu-settings") {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = amoledCardBorder(),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SettingsHeading(Icons.Filled.Menu, "Плавающее меню")
                            Text(
                                "Порядок действий, сторона экрана, закрепление и автоскрытие.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = { menuSettingsOpen = true }) { Text("Настроить меню") }
                        }
                    }
                }

                item("adblock") {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = amoledCardBorder(),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SettingsHeading(Icons.Filled.Lock, "Блокировка рекламы")
                            Text(
                                "Реклама и трекеры: EasyList, EasyPrivacy и фильтры AdGuard. " +
                                    "Списки встроены в приложение.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                modifier =
                                    Modifier.fillMaxWidth().toggleable(
                                        value = AdBlock.enabled,
                                        role = Role.Checkbox,
                                        onValueChange = { AdBlock.setEnabled(context, it) },
                                    ).padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = AdBlock.enabled, onCheckedChange = null)
                                Text("Блокировать рекламу", modifier = Modifier.padding(start = 8.dp))
                            }
                            Row(
                                modifier =
                                    Modifier.fillMaxWidth().toggleable(
                                        value = AdBlock.cosmetic,
                                        role = Role.Checkbox,
                                        onValueChange = { AdBlock.setCosmetic(context, it) },
                                    ).padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = AdBlock.cosmetic, onCheckedChange = null)
                                Text("Скрывать рекламные блоки", modifier = Modifier.padding(start = 8.dp))
                            }
                            AdBlock.loadError?.let { problem ->
                                Text(problem, color = MaterialTheme.colorScheme.error)
                                TextButton(onClick = { AdBlock.prepare(context) }) { Text("Повторить загрузку правил") }
                            }
                            Text(
                                adBlockSummary(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                item("profile") {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = amoledCardBorder(),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SettingsHeading(Icons.Filled.Person, "Профиль")
                            Text(
                                "Сохраните сайты, закладки и настройки в файл или восстановите их. " +
                                    "После импорта потребуется снова войти на сайты.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = {
                                    exportLauncher.launch(ProfileBackup.suggestedFileName())
                                }) { Text("Экспорт") }
                                TextButton(onClick = {
                                    importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                }) { Text("Импорт") }
                            }
                        }
                    }
                }

                item("update") {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = amoledCardBorder(),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SettingsHeading(Icons.Filled.Refresh, "Обновления")
                            Text(
                                "Установлена версия $versionName. Обновление скачивается с GitHub и ставится поверх.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(
                                enabled = busy == null,
                                onClick = { checkForUpdates() },
                            ) { Text(busy ?: "Проверить обновления") }
                            Row(
                                modifier =
                                    Modifier.fillMaxWidth().toggleable(
                                        value = notifyUpdates,
                                        role = Role.Checkbox,
                                        onValueChange = { setUpdateNotifications(it) },
                                    ).padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = notifyUpdates, onCheckedChange = null)
                                Text("Уведомлять о новых версиях", modifier = Modifier.padding(start = 8.dp))
                            }
                            Text(
                                "Проверка примерно раз в сутки. Скачивание и установка — только по вашему нажатию.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (!notificationsAvailable) {
                                TextButton(onClick = {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                                    )
                                }) { Text("Разрешить уведомления в Android") }
                            }
                        }
                    }
                }
            } else {
                if (search.isBlank()) {
                    recents.firstOrNull()?.let { first ->
                        item("continue") {
                            val progress =
                                remember(first.url, first.time) {
                                    ReadingState.progressFor(context, first.url)
                                }
                            ContinueReadingCard(first, agoLabel(first.time), progress) { onContinue(first) }
                        }
                    }
                    if (recents.size > 1) {
                        item("recent-title") { HomeSection("Недавние", "История", onHistory) }
                    }
                    items(recents.drop(1), key = { "recent-${it.url}" }) { recent ->
                        RecentReadingRow(recent, agoLabel(recent.time)) { onContinue(recent) }
                    }
                }
                item("sites-title") {
                    HomeSection("Мои сайты")
                    if (matchingSites.isEmpty()) {
                        Text(
                            if (search.isBlank()) {
                                "Нажмите «+» внизу, чтобы добавить первый сайт."
                            } else {
                                "Сайты не найдены"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(matchingSites, key = { "site-${it.id}" }) { site ->
                    HomeSiteRow(site, site.id == activeId, hiddenCounts[site.id] ?: 0) { onOpenSite(site) }
                }
                if (recents.size <= 1 || search.isNotBlank()) {
                    item("history") {
                        TextButton(onClick = onHistory, modifier = Modifier.fillMaxWidth()) { Text("История чтения") }
                    }
                }
                item("protection-summary") {
                    Card(
                        onClick = { settingsOpen = true },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = amoledCardBorder(),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                when {
                                    AdBlock.loadError != null -> "Не удалось загрузить защиту"
                                    AdBlock.enabled && AdBlock.cosmetic -> "Защита от рекламы включена"
                                    AdBlock.enabled -> "Сетевая блокировка включена"
                                    AdBlock.cosmetic -> "Скрытие рекламных блоков включено"
                                    else -> "Защита от рекламы выключена"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                "За этот запуск заблокировано ${AdBlock.blockedTotal} · Настроить",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    if (appearanceOpen) AppearanceDialog(onDismiss = { appearanceOpen = false })
    if (menuSettingsOpen) MenuSettingsDialog(onDismiss = { menuSettingsOpen = false })

    if (addOpen) {
        SiteEditorDialog(
            initial = null,
            onDismiss = { addOpen = false },
            onSave = { url, title, limit, zoom, dark -> onAddSite(url, title, limit, zoom, dark) },
        )
    }

    message?.let { text ->
        AlertDialog(
            onDismissRequest = { message = null },
            title = { Text("Готово") },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { message = null }) { Text("Закрыть") } },
        )
    }

    when (val state = update) {
        is UpdateChecker.Check.Newer -> {
            pendingRelease = state.release
            AlertDialog(
                onDismissRequest = { update = null },
                title = { Text("Доступна версия ${state.release.version}") },
                text = {
                    Text(
                        state.release.notes.ifBlank { "Новая версия на GitHub." } + "\n\nСкачать и установить?",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val release = pendingRelease
                        update = null
                        if (release == null) return@TextButton
                        busy = "Скачиваем…"
                        scope.launch {
                            val file =
                                withContext(Dispatchers.IO) {
                                    runCatching {
                                        UpdateChecker.download(context, release) { percent ->
                                            scope.launch(Dispatchers.Main.immediate) {
                                                busy = "Скачиваем… $percent%"
                                            }
                                        }
                                    }
                                }
                            busy = null
                            file.onSuccess { apk ->
                                runCatching { UpdateChecker.install(context, apk) }
                                    .onFailure { message = "Не удалось открыть установщик: ${it.message}" }
                            }.onFailure { message = "Загрузка не удалась: ${it.message}" }
                        }
                    }) { Text("Скачать") }
                },
                dismissButton = { TextButton(onClick = { update = null }) { Text("Позже") } },
            )
        }

        is UpdateChecker.Check.Actual ->
            AlertDialog(
                onDismissRequest = { update = null },
                title = { Text("Обновлений нет") },
                text = { Text("Установлена последняя версия ${state.version}.") },
                confirmButton = { TextButton(onClick = { update = null }) { Text("Закрыть") } },
            )

        is UpdateChecker.Check.Failed ->
            AlertDialog(
                onDismissRequest = { update = null },
                title = { Text("Не удалось проверить") },
                text = { Text(state.message) },
                confirmButton = { TextButton(onClick = { update = null }) { Text("Закрыть") } },
            )

        null -> Unit
    }
}

/** «только что», «12 мин назад», «сегодня», «вчера», «3 дня назад». */
private fun agoLabel(time: Long): String {
    val now = System.currentTimeMillis()
    val minutes = ((now - time) / 60_000).coerceAtLeast(0)
    val days = ((now - time) / 86_400_000).coerceAtLeast(0)
    return when {
        minutes < 1 -> "только что"
        minutes < 60 -> "$minutes мин назад"
        days < 1 -> "сегодня"
        days == 1L -> "вчера"
        else -> "$days дн назад"
    }
}

/** Строка под галочками: сколько правил загружено и сколько запросов заблокировано. */
@Composable
private fun adBlockSummary(): String {
    val stats = AdBlock.stats
    val blocked = AdBlock.blockedTotal
    if (!AdBlock.enabled && !AdBlock.cosmetic) return "Блокировка и скрытие рекламы выключены."
    if (AdBlock.loadError != null) return "Защита ожидает повторной загрузки правил."
    if (stats == null) return "Правила загружаются…"
    val rules = stats.hostRules + stats.pathRules
    val tail = if (blocked > 0) ", заблокировано запросов: $blocked" else ""
    val network = if (AdBlock.enabled) "$rules сетевых" else "сетевая блокировка выключена"
    val cosmetic = if (AdBlock.cosmetic) "${stats.cosmeticRules} косметических" else "скрытие выключено"
    return "Правил: $network, $cosmetic$tail"
}
