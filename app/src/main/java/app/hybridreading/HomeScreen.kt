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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalDensity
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
    onBookmarks: () -> Unit,
    onMenu: () -> Unit,
    checkUpdatesOnOpen: Boolean = false,
    onUpdatesOpened: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Счётчики скрытых блоков считаем один раз на список, а не в каждой карточке при рекомпозиции.
    val hiddenCounts =
        remember(sites, UiState.resumeTick) {
            sites.associate { it.id to HiddenBlocks.count(context, it.id) }
        }
    var addOpen by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    // Пересчитывается при возврате в приложение и после импорта профиля.
    val bookmarkCount =
        remember(UiState.resumeTick, message, History.bookmarkRevision) {
            History.bookmarks(context).size
        }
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
    val notificationsAvailable = UpdateMonitor.canNotify(context)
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

    val exportLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json"),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(ProfileBackup.buildJson(context).toByteArray())
                } ?: error("Не удалось открыть файл")
            }.onSuccess { message = "Профиль сохранён" }
                .onFailure { message = "Экспорт не удался: ${it.message}" }
        }

    val importLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            runCatching {
                val text =
                    context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()
                        ?.use { it.readText() }
                        ?: error("Не удалось прочитать файл")
                ProfileBackup.restore(context, text)
            }.onSuccess { message = "Импорт: $it. Входы на сайтах нужно выполнить заново." }
                .onFailure { message = "Импорт не удался: ${it.message}" }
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
                            Icon(Icons.Filled.ArrowBack, contentDescription = "Назад к чтению")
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
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            state = if (settingsOpen) settingsScroll else readingScroll,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (settingsOpen) {
                item("appearance") {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Внешний вид",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "Фон, цвет кнопок и градиент из двух или трёх цветов.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            AccentButton(onClick = { appearanceOpen = true }, modifier = Modifier.fillMaxWidth()) {
                                Text("Редактировать внешний вид")
                            }
                        }
                    }
                }

                item("adblock") {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "Блокировка рекламы",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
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
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Профиль",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "Экспорт сохраняет сайты, лимиты кэша и скрытые блоки в файл; импорт возвращает их " +
                                    "после переустановки. Куки и входы в файл не попадают.",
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
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "Обновления",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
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

                item("menu-settings") {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                "Плавающее меню",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "Порядок действий, сторона экрана, закрепление и автоскрытие.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = { menuSettingsOpen = true }) { Text("Настроить меню") }
                        }
                    }
                }
            } else {
                if (recents.isNotEmpty()) {
                    val first = recents.first()
                    item("continue") {
                        Card(
                            colors =
                                CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                ),
                        ) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Filled.PlayArrow,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                    Text(
                                        "ВЫ ОСТАНОВИЛИСЬ ЗДЕСЬ",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(start = 6.dp),
                                    )
                                }
                                Text(
                                    first.title.ifBlank { UrlTools.host(first.url) ?: first.url },
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    (UrlTools.host(first.url) ?: first.url) + " · " + agoLabel(first.time),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                                )
                                AccentButton(
                                    onClick = { onContinue(first) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                    Text("Продолжить чтение", Modifier.padding(start = 6.dp))
                                }
                            }
                        }
                    }
                    if (recents.size > 1) {
                        item("recent-title") {
                            Text(
                                "Ранее открытые",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        items(recents.drop(1), key = { "recent-${it.url}" }) { recent ->
                            Card(
                                onClick = { onContinue(recent) },
                                colors =
                                    CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    ),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            recent.title.ifBlank { UrlTools.host(recent.url) ?: recent.url },
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            (UrlTools.host(recent.url) ?: recent.url) + " · " + agoLabel(recent.time),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(
                                        "Открыть",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(start = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                item("add") {
                    AccentButton(onClick = { addOpen = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Text("Добавить сайт", Modifier.padding(start = 8.dp))
                    }
                }

                item("sites-title") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Ваши сайты",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        if (sites.isEmpty()) {
                            Text(
                                "Добавьте первый сайт, чтобы начать чтение.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                items(sites, key = { it.id }) { site ->
                    Card(
                        onClick = { onOpenSite(site) },
                        colors =
                            CardDefaults.cardColors(
                                containerColor =
                                    if (site.id == activeId) {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                            ),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    site.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    UrlTools.host(site.url) ?: site.id,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val hidden = hiddenCounts[site.id] ?: 0
                            if (hidden > 0) {
                                Text(
                                    "скрыто блоков: $hidden",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }

                item("library") {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Библиотека",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                val stacked = maxWidth < 300.dp || LocalDensity.current.fontScale > 1.3f
                                if (stacked) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(
                                            onClick = onHistory,
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = MaterialTheme.shapes.medium,
                                        ) { Text("История") }
                                        FilledTonalButton(
                                            onClick = onBookmarks,
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = MaterialTheme.shapes.medium,
                                        ) { Text(if (bookmarkCount > 0) "Закладки ($bookmarkCount)" else "Закладки") }
                                    }
                                } else {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(
                                            onClick = onHistory,
                                            modifier = Modifier.weight(1f),
                                            shape = MaterialTheme.shapes.medium,
                                        ) { Text("История") }
                                        FilledTonalButton(
                                            onClick = onBookmarks,
                                            modifier = Modifier.weight(1f),
                                            shape = MaterialTheme.shapes.medium,
                                        ) { Text(if (bookmarkCount > 0) "Закладки ($bookmarkCount)" else "Закладки") }
                                    }
                                }
                            }
                            Text(
                                if (bookmarkCount > 0) {
                                    "В закладках $bookmarkCount ${pages(
                                        bookmarkCount,
                                    )}. Звезда в меню на странице добавляет и убирает."
                                } else {
                                    "Звезда в меню на странице добавляет закладку — потом они открываются здесь."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                item("hint") {
                    Text(
                        "Долгое нажатие на сайт в меню — правка названия, ссылки, лимита кэша и скрытых блоков.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                item("protection-summary") {
                    Card(
                        onClick = { settingsOpen = true },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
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
                                "Заблокировано за запуск: ${AdBlock.blockedTotal} · Настройки защиты",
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
                                            busy = "Скачиваем… $percent%"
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

/** «страница / страницы / страниц». */
private fun pages(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    return when {
        mod100 in 11..14 -> "страниц"
        mod10 == 1 -> "страница"
        mod10 in 2..4 -> "страницы"
        else -> "страниц"
    }
}
