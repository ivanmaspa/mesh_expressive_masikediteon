@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package ru.mesh.expressive.feature.cdz

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Web
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.mesh.expressive.data.repository.AiRepository
import ru.mesh.expressive.data.repository.CdzSolveClient
import ru.mesh.expressive.ui.components.AiCopyTasksIcon
import ru.mesh.expressive.ui.components.ExpressiveIconButton
import ru.mesh.expressive.ui.components.LocalBlurredWallpaper
import ru.mesh.expressive.ui.components.M3CircularWavyLoader
import ru.mesh.expressive.ui.components.cardBackdropBlur
import ru.mesh.expressive.ui.theme.ExpressiveCardShape
import ru.mesh.expressive.ui.theme.ExpressiveHeroShape
import ru.mesh.expressive.ui.theme.PillShape

/**
 * Нативное окно ЦДЗ (порт MESHFOSS `CdzNativeScreen`) на Compose expressive.
 *
 * Экран не содержит сетевой логики: он рисует [CdzSolveViewModel] и вызывает
 * её команды. Так UI остаётся модульным, а прохождение попытки можно менять
 * независимо от вёрстки.
 */
@Composable
fun CdzNativeScreen(
    viewModel: CdzSolveViewModel,
    title: String = "ЦДЗ",
    pageUrl: String = CdzSolveClient.BASE,
    hasWallpaper: Boolean = false,
    onClose: () -> Unit,
    onOpenResult: (String) -> Unit,
    onOpenInBrowser: (() -> Unit)? = null,
    onOpenExternalBrowser: (() -> Unit)? = null,
) {
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var confirmFinish by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var confirmStart by remember { mutableStateOf(false) }
    var aiSheetVisible by remember { mutableStateOf(false) }
    var aiPreparedAssets by remember(viewModel.attemptId) { mutableStateOf<CdzAiPreparedState?>(null) }
    var aiPreparingImages by remember { mutableStateOf(false) }
    var aiImageCount by remember(viewModel.attemptId, viewModel.tasks) { mutableIntStateOf(0) }
    var aiPromptMode by remember { mutableStateOf(CdzPromptMode.SCRIPT) }
    var aiScriptText by remember(viewModel.attemptId) { mutableStateOf("") }
    var aiApplyingScript by remember { mutableStateOf(false) }
    var aiReport by remember(viewModel.attemptId) { mutableStateOf<CdzAiBatchSaveReport?>(null) }
    var aiExportFeedback by remember { mutableStateOf<String?>(null) }
    val aiEndpoint = remember { viewModel.aiEndpoints.activeReadyEndpoint() }
    val aiRepository = remember { AiRepository() }
    var aiSolving by remember { mutableStateOf(false) }

    fun resultUrl(attemptId: Long) =
        "${CdzSolveClient.BASE}/exam/challenge/${viewModel.challengeCode}/attempt/$attemptId"

    fun solveWithAi() {
        val endpoint = aiEndpoint ?: return
        if (aiSolving || viewModel.busy || viewModel.tasks.isEmpty()) return
        aiSolving = true
        coroutineScope.launch {
            try {
                val tasks = viewModel.tasks
                val extracted = collectCdzImages(tasks)
                val prompt = buildCdzPromptText(
                    title = title,
                    tasks = tasks,
                    mode = CdzPromptMode.SCRIPT,
                    copiedImagesCount = 0,
                    failedImageLinks = emptyList(),
                    imageTagsByTask = extracted.imageTagsByTask,
                )
                val aiResult = aiRepository.complete(endpoint, prompt)
                if (aiResult.isFailure) {
                    val failure = aiResult.exceptionOrNull()
                    snackbar.showSnackbar("ИИ: ${failure?.message ?: "ошибка запроса"}")
                    return@launch
                }
                val answer = aiResult.getOrThrow()
                aiScriptText = answer
                aiReport = null
                aiSheetVisible = true
                snackbar.showSnackbar(
                    "ИИ подготовил ответы. Проверьте их и нажмите «Применить» для сохранения."
                )
            } finally {
                aiSolving = false
            }
        }
    }

    LaunchedEffect(viewModel.message) {
        val text = viewModel.message ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        viewModel.consumeMessage()
    }

    fun requestClose() {
        if (viewModel.phase == CdzPhase.Game && viewModel.hasUnsaved) {
            confirmLeave = true
        } else {
            onClose()
        }
    }

    BackHandler { requestClose() }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = if (hasWallpaper) {
                Color.Transparent
            } else {
                MaterialTheme.colorScheme.background.copy(alpha = 1f)
            },
            topBar = {
                CdzHeader(
                    title = title,
                    showHistory = viewModel.phase != CdzPhase.Loading,
                    showCopyAi = viewModel.phase == CdzPhase.Game && viewModel.tasks.isNotEmpty(),
                    exportingAi = aiPreparingImages && !aiSheetVisible,
                    showAiSolve = aiEndpoint != null &&
                        viewModel.phase == CdzPhase.Game &&
                        viewModel.tasks.isNotEmpty(),
                    solvingAi = aiSolving,
                    onAiSolve = ::solveWithAi,
                    hasWallpaper = hasWallpaper,
                    onClose = ::requestClose,
                    onCopyForAi = {
                        aiExportFeedback = null
                        val extracted = collectCdzImages(viewModel.tasks)
                        aiImageCount = extracted.imagesArray.length()
                        aiSheetVisible = true
                        if (aiImageCount > 0 && aiPreparedAssets == null && !aiPreparingImages) {
                            aiPreparingImages = true
                            coroutineScope.launch {
                                try {
                                    aiPreparedAssets = prepareNativeCdzAiAssets(
                                        context = context,
                                        pageUrl = pageUrl,
                                        tasks = viewModel.tasks,
                                    )
                                } finally {
                                    aiPreparingImages = false
                                }
                            }
                        }
                    },
                    onHistory = viewModel::showHistory,
                    onRefresh = viewModel::openChallenge,
                    onOpenInBrowser = onOpenInBrowser,
                    onOpenExternalBrowser = onOpenExternalBrowser,
                )
            },
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (viewModel.phase == CdzPhase.Game) {
                    val currentId = viewModel.tasks.getOrNull(viewModel.current)?.id
                    val currentSaved = currentId != null && viewModel.isDone(currentId)
                    ProvideOpaqueCdzSurfaces {
                        GameActions(
                            busy = viewModel.busy,
                            canPrev = viewModel.current > 0,
                            canNext = viewModel.current < viewModel.total - 1,
                            isCurrentSaved = currentSaved,
                            onPrev = { viewModel.selectTask(viewModel.current - 1) },
                            onNext = { viewModel.selectTask(viewModel.current + 1) },
                            onSave = viewModel::saveCurrent,
                        )
                    }
                }
            },
        ) { padding ->
        ProvideOpaqueCdzSurfaces {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                AnimatedContent(
                    targetState = viewModel.phase,
                    transitionSpec = { cdzPhaseTransition() },
                    label = "cdzPhase",
                    modifier = Modifier.fillMaxSize(),
                ) { phase ->
                    when (phase) {
                        CdzPhase.Loading -> LoadingPanel(
                            error = viewModel.error,
                            onRetry = viewModel::openChallenge,
                            onOpenInBrowser = onOpenInBrowser,
                        )
                        CdzPhase.Choice -> ChoicePanel(
                            viewModel = viewModel,
                            onContinue = viewModel::beginAttempt,
                            onStart = { confirmStart = true },
                            onHistory = viewModel::showHistory,
                        )
                        CdzPhase.Game -> GamePanel(
                            viewModel = viewModel,
                            onFinish = { confirmFinish = true },
                        )
                    }
                }
            }
        }
    }

    if (confirmStart) {
        AlertDialog(
            onDismissRequest = { confirmStart = false },
            shape = ExpressiveHeroShape,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            title = { Text("Начать попытку?") },
            text = {
                Text(
                    if (viewModel.attemptCount > 0) {
                        "У вас уже было попыток: ${viewModel.attemptCount}. Новая начнётся сразу после подтверждения."
                    } else {
                        "Новая попытка начнётся сразу после подтверждения."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmStart = false
                        viewModel.beginAttempt()
                    },
                    shape = PillShape,
                ) { Text("Начать") }
            },
            dismissButton = {
                TextButton(onClick = { confirmStart = false }) { Text("Отмена") }
            },
        )
    }

    if (confirmFinish) {
        CdzConfirmFinishDialog(
            done = viewModel.solvedCount,
            total = viewModel.total,
            hasUnsaved = viewModel.hasUnsaved,
            onConfirm = {
                confirmFinish = false
                viewModel.finishAttempt()
            },
            onDismiss = { confirmFinish = false },
        )
    }

    if (confirmLeave) {
        CdzConfirmLeaveDialog(
            onConfirm = {
                confirmLeave = false
                onClose()
            },
            onDismiss = { confirmLeave = false },
        )
    }

    viewModel.result?.let { result ->
        AlertDialog(
            onDismissRequest = {
                viewModel.dismissResult()
                onClose()
            },
            shape = ExpressiveHeroShape,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Попытка завершена") },
            text = {
                Text(
                    if (result.score >= 0 && result.max >= 0) {
                        "Результат: ${result.score} из ${result.max}."
                    } else {
                        "Ответы отправлены на проверку."
                    }
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (viewModel.attemptId > 0L) {
                        TextButton(onClick = {
                            val attempt = viewModel.attemptId
                            viewModel.dismissResult()
                            onOpenResult(resultUrl(attempt))
                            onClose()
                        }) { Text("Результат") }
                    }
                    TextButton(onClick = {
                        viewModel.dismissResult()
                        onClose()
                    }) { Text("Закрыть") }
                }
            },
        )
    }

    if (viewModel.historyVisible) {
        AlertDialog(
            onDismissRequest = viewModel::dismissHistory,
            shape = ExpressiveHeroShape,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("История попыток") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (viewModel.historyLoading) {
                        M3CircularWavyLoader(size = 24.dp)
                    }
                    val error = viewModel.historyError
                    when {
                        error != null && viewModel.historyAttempts.isEmpty() -> {
                            Text(error, color = MaterialTheme.colorScheme.error)
                        }
                        viewModel.historyAttempts.isEmpty() && !viewModel.historyLoading -> {
                            Text("Завершённых попыток пока нет.")
                        }
                        else -> {
                            viewModel.historyAttempts.forEach { entry ->
                                HistoryRow(
                                    entry = entry,
                                    onClick = {
                                        viewModel.dismissHistory()
                                        onOpenResult(resultUrl(entry.attemptId))
                                        onClose()
                                    },
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::dismissHistory) {
                    Text("Закрыть")
                }
            },
        )
    }

    ProvideOpaqueCdzSurfaces {
        CdzAiAssistantSheet(
            visible = aiSheetVisible,
            taskCount = viewModel.tasks.size,
                imageCount = aiImageCount,
                preparedImagesCount = aiPreparedAssets?.preparedImages?.size ?: 0,
                preparingImages = aiPreparingImages,
                promptMode = aiPromptMode,
                onPromptModeChange = { aiPromptMode = it },
                exportFeedback = aiExportFeedback,
                onExport = { mode, destination ->
                    coroutineScope.launch {
                        val status = performCdzAiExport(
                            context = context,
                            title = title,
                            tasks = viewModel.tasks,
                            mode = mode,
                            assets = aiPreparedAssets,
                            destination = destination,
                        )
                        aiExportFeedback = status
                        Toast.makeText(context, status, Toast.LENGTH_SHORT).show()
                    }
                },
                scriptText = aiScriptText,
                onScriptTextChange = {
                    aiScriptText = it
                    if (aiReport != null) aiReport = null
                },
                onPasteScript = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val pasted = clipboard.primaryClip
                        ?.takeIf { it.itemCount > 0 }
                        ?.getItemAt(0)
                        ?.coerceToText(context)
                        ?.toString()
                        .orEmpty()
                    if (pasted.isBlank()) {
                        Toast.makeText(context, "В буфере обмена нет текста", Toast.LENGTH_SHORT).show()
                    } else {
                        aiScriptText = pasted
                        aiReport = null
                    }
                },
                onClearScript = {
                    aiScriptText = ""
                    aiReport = null
                },
                applyingScript = aiApplyingScript,
                onApplyScript = {
                    if (aiApplyingScript || aiScriptText.isBlank()) return@CdzAiAssistantSheet
                    aiApplyingScript = true
                    aiReport = null
                    coroutineScope.launch {
                        try {
                            val res = viewModel.applyAndSaveAiScriptAnswers(aiScriptText)
                            aiReport = res
                            if (res.fatalError == null && res.savedCount > 0) {
                                Toast.makeText(
                                    context,
                                    "Сохранено ответов: ${res.savedCount} из ${res.totalAttempted}",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        } finally {
                            aiApplyingScript = false
                        }
                    }
                },
            report = aiReport,
            onDismiss = { aiSheetVisible = false },
        )
    }
    }
}

/**
 * Хедер нативного экрана ЦДЗ в стиле хедера приложения:
 * закруглённый низ 24.dp, surfaceContainer, кнопка выхода слева и действия справа
 * (экспорт заданий с фото для ИИ, история, обновить, открыть в браузере).
 */
@Composable
internal fun CdzHeader(
    title: String,
    showHistory: Boolean,
    showCopyAi: Boolean,
    exportingAi: Boolean = false,
    showAiSolve: Boolean = false,
    solvingAi: Boolean = false,
    onAiSolve: () -> Unit = {},
    applyStatusBarPadding: Boolean = true,
    hasWallpaper: Boolean = false,
    onClose: () -> Unit,
    onCopyForAi: () -> Unit,
    onHistory: () -> Unit,
    onRefresh: () -> Unit,
    onOpenInBrowser: (() -> Unit)? = null,
    onOpenExternalBrowser: (() -> Unit)? = null,
) {
    val headerShape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)
    var browserMenuExpanded by remember { mutableStateOf(false) }
    val blurredWallpaper = LocalBlurredWallpaper.current
    val headerContainerColor = MaterialTheme.colorScheme.surfaceContainer.let { base ->
        when {
            hasWallpaper && blurredWallpaper.androidBitmap != null && base.alpha >= 0.99f -> base.copy(alpha = 0.78f)
            hasWallpaper -> base
            else -> base.copy(alpha = 1f)
        }
    }

    Surface(
        shape = headerShape,
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (hasWallpaper) {
                    Modifier.cardBackdropBlur(headerShape)
                } else {
                    Modifier
                }
            )
            .background(headerContainerColor, headerShape),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (applyStatusBarPadding) {
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsTopHeight(WindowInsets.statusBars)
                )
            }
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                title = {
                    Text(
                        text = title.ifBlank { "ЦДЗ" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    ExpressiveIconButton(
                        tooltipText = "Выйти",
                        onClick = onClose,
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Выйти")
                    }
                },
                actions = {
                    if (showAiSolve) {
                        ExpressiveIconButton(
                            tooltipText = "Решить через ИИ",
                            enabled = !solvingAi,
                            onClick = onAiSolve,
                        ) {
                            if (solvingAi) {
                                M3CircularWavyLoader(size = 20.dp)
                            } else {
                                Icon(Icons.Rounded.Bolt, contentDescription = "Решить через ИИ")
                            }
                        }
                    }
                    if (showCopyAi) {
                        ExpressiveIconButton(
                            tooltipText = "Копировать задания для ИИ",
                            enabled = !exportingAi,
                            onClick = onCopyForAi,
                        ) {
                            if (exportingAi) {
                                M3CircularWavyLoader(size = 20.dp)
                            } else {
                                AiCopyTasksIcon()
                            }
                        }
                    }
                    if (showHistory) {
                        ExpressiveIconButton(
                            tooltipText = "История попыток",
                            onClick = onHistory,
                        ) {
                            Icon(Icons.Rounded.History, contentDescription = "История попыток")
                        }
                    }
                    ExpressiveIconButton(
                        tooltipText = "Обновить",
                        onClick = onRefresh,
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Обновить")
                    }
                    if (onOpenInBrowser != null || onOpenExternalBrowser != null) {
                        Box {
                            ExpressiveIconButton(
                                tooltipText = "Открыть в браузере",
                                onClick = {
                                    if (onOpenInBrowser != null && onOpenExternalBrowser != null) {
                                        browserMenuExpanded = true
                                    } else {
                                        (onOpenInBrowser ?: onOpenExternalBrowser)?.invoke()
                                    }
                                },
                            ) {
                                Icon(
                                    Icons.Rounded.OpenInBrowser,
                                    contentDescription = "Открыть в браузере",
                                )
                            }
                            MaterialTheme(
                                shapes = MaterialTheme.shapes.copy(extraSmall = RoundedCornerShape(16.dp)),
                            ) {
                                DropdownMenu(
                                    expanded = browserMenuExpanded,
                                    onDismissRequest = { browserMenuExpanded = false },
                                ) {
                                    if (onOpenInBrowser != null) {
                                        DropdownMenuItem(
                                            leadingIcon = {
                                                Icon(Icons.Rounded.Web, contentDescription = null)
                                            },
                                            text = { Text("Встроенный браузер") },
                                            onClick = {
                                                browserMenuExpanded = false
                                                onOpenInBrowser()
                                            },
                                        )
                                    }
                                    if (onOpenExternalBrowser != null) {
                                        DropdownMenuItem(
                                            leadingIcon = {
                                                Icon(Icons.Rounded.Public, contentDescription = null)
                                            },
                                            text = { Text("Внешний браузер") },
                                            onClick = {
                                                browserMenuExpanded = false
                                                onOpenExternalBrowser()
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                ),
            )
        }
    }
}

@Composable
private fun ProvideOpaqueCdzSurfaces(content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val opaqueScheme = remember(scheme) { scheme.withOpaqueSurfaces() }
    MaterialTheme(colorScheme = opaqueScheme, content = content)
}

private fun ColorScheme.withOpaqueSurfaces(): ColorScheme = copy(
    surfaceContainerLowest = surfaceContainerLowest.copy(alpha = 1f),
    surfaceContainerLow = surfaceContainerLow.copy(alpha = 1f),
    surfaceContainer = surfaceContainer.copy(alpha = 1f),
    surfaceContainerHigh = surfaceContainerHigh.copy(alpha = 1f),
    surfaceContainerHighest = surfaceContainerHighest.copy(alpha = 1f),
    surfaceVariant = surfaceVariant.copy(alpha = 1f),
    primaryContainer = primaryContainer.copy(alpha = 1f),
    secondaryContainer = secondaryContainer.copy(alpha = 1f),
    tertiaryContainer = tertiaryContainer.copy(alpha = 1f),
    errorContainer = errorContainer.copy(alpha = 1f),
)

@Composable
private fun CdzCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = ExpressiveCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp,
    ) {
        content()
    }
}

@Composable
private fun HistoryRow(
    entry: CdzHistoryEntry,
    onClick: () -> Unit,
) {
    val number = entry.number.takeIf { it > 0 }?.toString() ?: "?"
    val date = entry.startedAt.take(16).replace('T', ' ')
    val got = if (entry.score >= 0) historyScore(entry.score) else "—"
    val max = if (entry.maxScore >= 0) historyScore(entry.maxScore) else "—"
    Surface(
        onClick = onClick,
        shape = ExpressiveCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Text(
                    text = number,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$got / $max",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = date,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun historyScore(value: Double): String =
    if (value.isFinite() && value % 1.0 == 0.0) value.toInt().toString() else value.toString()

@Composable
private fun LoadingPanel(
    error: String?,
    onRetry: () -> Unit,
    onOpenInBrowser: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = ExpressiveHeroShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 2.dp,
        ) {
            Column(
                modifier = Modifier.padding(26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (error == null) {
                    M3CircularWavyLoader(size = 56.dp)
                    Text(
                        text = "Готовим задание",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Проверяем попытки на сервере…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                } else {
                    Text(
                        text = "Не удалось открыть",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                    Button(
                        onClick = onRetry,
                        shape = PillShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                    ) {
                        Text("Повторить", fontWeight = FontWeight.SemiBold)
                    }
                    if (onOpenInBrowser != null) {
                        FilledTonalButton(
                            onClick = onOpenInBrowser,
                            shape = PillShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                        ) {
                            Text("Встроенный браузер", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChoicePanel(
    viewModel: CdzSolveViewModel,
    onContinue: () -> Unit,
    onStart: () -> Unit,
    onHistory: () -> Unit,
) {
    CdzChoicePanelContent(
        attemptCount = viewModel.attemptCount,
        hasLastAttempt = viewModel.lastAttemptId != null,
        busy = viewModel.busy,
        error = viewModel.error,
        onContinue = onContinue,
        onStart = onStart,
        onHistory = onHistory,
        onRetry = viewModel::openChallenge,
    )
}

@Composable
internal fun CdzChoicePanelContent(
    attemptCount: Int,
    hasLastAttempt: Boolean,
    busy: Boolean,
    error: String?,
    onContinue: () -> Unit,
    onStart: () -> Unit,
    onHistory: () -> Unit,
    onRetry: () -> Unit,
) {
    val statusLine = when {
        attemptCount > 0 && hasLastAttempt -> "Попыток: $attemptCount · есть незавершённая"
        attemptCount > 0 -> "Предыдущих попыток: $attemptCount"
        else -> "Черновик сохраняется на устройстве"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = ExpressiveHeroShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Assignment,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Попытка ЦДЗ",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = statusLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = if (hasLastAttempt) onContinue else onStart,
                        enabled = !busy,
                        shape = PillShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                    ) {
                        Text(
                            text = if (hasLastAttempt) {
                                "Продолжить попытку"
                            } else if (attemptCount > 0) {
                                "Начать новую попытку"
                            } else {
                                "Начать попытку"
                            },
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    if (hasLastAttempt) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = onStart,
                                enabled = !busy,
                                shape = PillShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                            ) {
                                Text("Новая", fontWeight = FontWeight.Medium)
                            }
                            OutlinedButton(
                                onClick = onHistory,
                                enabled = !busy,
                                shape = PillShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("История")
                            }
                        }
                    } else {
                        OutlinedButton(
                            onClick = onHistory,
                            enabled = !busy,
                            shape = PillShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("История попыток")
                        }
                    }
                }

                if (busy) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        M3CircularWavyLoader(size = 22.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Проверяем попытки на сервере…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        error?.let { errorMessage ->
            CdzCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(errorMessage, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = onRetry) {
                        Text("Повторить")
                    }
                }
            }
        }
    }
}

@Composable
private fun GamePanel(
    viewModel: CdzSolveViewModel,
    onFinish: () -> Unit,
) {
    val listState = rememberLazyListState()
    val scrollState = rememberScrollState()
    LaunchedEffect(viewModel.current, viewModel.total) {
        if (viewModel.total <= 0) return@LaunchedEffect
        val target = viewModel.current.coerceIn(0, viewModel.total - 1)
        val layoutInfo = listState.layoutInfo
        val visible = layoutInfo.visibleItemsInfo
        if (visible.isEmpty()) return@LaunchedEffect
        val viewportStart = layoutInfo.viewportStartOffset
        val viewportEnd = layoutInfo.viewportEndOffset
        val itemInfo = visible.firstOrNull { it.index == target }
        val isFullyVisible = itemInfo != null &&
            itemInfo.offset >= viewportStart &&
            (itemInfo.offset + itemInfo.size) <= viewportEnd
        if (!isFullyVisible) {
            val firstVisibleIdx = visible.first().index
            val scrollTarget = if (target < firstVisibleIdx || (itemInfo != null && itemInfo.offset < viewportStart)) {
                (target - 1).coerceAtLeast(0)
            } else {
                (target - 2).coerceAtLeast(0)
            }
            listState.animateScrollToItem(scrollTarget)
        }
    }
    LaunchedEffect(viewModel.current) {
        // При смене задания возвращаемся к началу вопроса, иначе свайп
        // оставляет пользователя в середине предыдущего текста.
        scrollState.scrollTo(0)
    }
    Column(modifier = Modifier.fillMaxSize()) {
        CdzGameTopStrip(
            total = viewModel.total,
            current = viewModel.current,
            listState = listState,
            isDone = { index -> viewModel.tasks.getOrNull(index)?.let { viewModel.isDone(it.id) } == true },
            isAnswered = { index -> viewModel.tasks.getOrNull(index)?.let { viewModel.isAnswered(it.id) } == true },
            onSelectTask = viewModel::selectTask,
            onFinish = onFinish,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scrollState)
                .swipeCdzTasks(
                    onPrev = {
                        if (viewModel.current > 0) {
                            viewModel.selectTask(viewModel.current - 1)
                        }
                    },
                    onNext = {
                        if (viewModel.current < viewModel.total - 1) {
                            viewModel.selectTask(viewModel.current + 1)
                        }
                    },
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AnimatedContent(
                targetState = viewModel.current,
                transitionSpec = {
                    cdzTaskTransition(if (targetState >= initialState) 1 else -1)
                },
                label = "cdzTask",
                modifier = Modifier.fillMaxWidth(),
            ) { index ->
                val task = viewModel.tasks.getOrNull(index)
                if (task == null) {
                    Text("Ошибка", color = MaterialTheme.colorScheme.error)
                } else {
                    val answer = viewModel.answerOf(task.id)
                    val inline = isInlineChoice(task.type)
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        CdzCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (inline) {
                                    CdzInlineChoiceContent(
                                        task = task,
                                        answer = answer,
                                        onChanged = { next ->
                                            viewModel.updateAnswer(task.id, next)
                                        },
                                    )
                                } else if (isGapTextInput(task.type)) {
                                    CdzGapTextQuestionContent(
                                        task = task,
                                        answer = answer,
                                    )
                                } else {
                                    CdzQuestionContent(
                                        elements = task.question,
                                        onDownloadVideo = viewModel::downloadTaskMedia,
                                    )
                                }
                            }
                        }
                        if (!inline) {
                            CdzCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Text(
                                        text = "Ваш ответ",
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    CdzAnswerContent(
                                        task = task,
                                        answer = answer,
                                        onChanged = { next ->
                                            viewModel.updateAnswer(task.id, next)
                                        },
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskNumberChip(
    number: Int,
    current: Boolean,
    done: Boolean,
    answered: Boolean,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val width by animateDpAsState(
        targetValue = if (current) 48.dp else 38.dp,
        animationSpec = CdzMotion.spatialFastDp(),
        label = "taskChipWidth",
    )
    val corner by animateDpAsState(
        targetValue = if (current) 19.dp else 12.dp,
        animationSpec = CdzMotion.spatialFastDp(),
        label = "taskChipCorner",
    )
    val container by animateColorAsState(
        targetValue = when {
            current -> MaterialTheme.colorScheme.primary
            done -> MaterialTheme.colorScheme.primaryContainer
            answered -> MaterialTheme.colorScheme.tertiaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = CdzMotion.effectsFastColor(),
        label = "taskChipContainer",
    )
    val content by animateColorAsState(
        targetValue = when {
            current -> MaterialTheme.colorScheme.onPrimary
            done -> MaterialTheme.colorScheme.onPrimaryContainer
            answered -> MaterialTheme.colorScheme.onTertiaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = CdzMotion.effectsFastColor(),
        label = "taskChipContent",
    )
    Surface(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        shape = RoundedCornerShape(corner),
        color = container,
        contentColor = content,
        modifier = Modifier
            .width(width)
            .height(38.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = number.toString(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
internal fun CdzGameTopStrip(
    total: Int,
    current: Int,
    listState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    isDone: (Int) -> Boolean,
    isAnswered: (Int) -> Boolean,
    onSelectTask: (Int) -> Unit,
    onFinish: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LazyRow(
            state = listState,
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(total) { index ->
                TaskNumberChip(
                    number = index + 1,
                    current = index == current,
                    done = isDone(index),
                    answered = isAnswered(index),
                    onClick = { onSelectTask(index) },
                )
            }
        }
        FilledTonalButton(
            onClick = onFinish,
            shape = PillShape,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            ),
            modifier = Modifier.height(38.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.DoneAll,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "Сдать",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
internal fun CdzConfirmFinishDialog(
    done: Int,
    total: Int,
    hasUnsaved: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val incomplete = done < total || hasUnsaved
    val body = buildString {
        if (incomplete) {
            append("Сохранено только $done заданий из $total.")
            append("\nНесохранённые задания не будут отправлены.")
        } else {
            append("Сохранено $done заданий из $total.")
        }
        append("\nПосле завершения изменить ответы нельзя.")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = ExpressiveHeroShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = {
            Icon(
                imageVector = Icons.Rounded.TaskAlt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text("Завершить попытку?") },
        text = { Text(body) },
        confirmButton = {
            if (incomplete) {
                Button(
                    onClick = onDismiss,
                    shape = PillShape,
                ) {
                    Text("Продолжить")
                }
            } else {
                Button(
                    onClick = onConfirm,
                    shape = PillShape,
                ) {
                    Text("Завершить")
                }
            }
        },
        dismissButton = {
            if (incomplete) {
                TextButton(
                    onClick = onConfirm,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text("Завершить")
                }
            } else {
                TextButton(onClick = onDismiss) { Text("Отмена") }
            }
        },
    )
}

@Composable
internal fun CdzConfirmLeaveDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = ExpressiveHeroShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ExitToApp,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
        },
        title = { Text("Выйти из задания?") },
        text = {
            Text("Несохранённые ответы останутся только в черновике на устройстве.")
        },
        confirmButton = {
            FilledTonalButton(
                onClick = onConfirm,
                shape = PillShape,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
            ) { Text("Выйти") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
internal fun GameActions(
    busy: Boolean,
    canPrev: Boolean,
    canNext: Boolean,
    isCurrentSaved: Boolean = false,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSave: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = PillShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 4.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NavArrow(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    description = "Предыдущее задание",
                    enabled = canPrev,
                    onClick = onPrev,
                )
                Button(
                    onClick = onSave,
                    enabled = !busy,
                    shape = PillShape,
                    colors = if (isCurrentSaved) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                ) {
                    if (isCurrentSaved) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = if (isCurrentSaved) "Сохранено" else "Сохранить ответ",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                NavArrow(
                    icon = Icons.AutoMirrored.Rounded.ArrowForward,
                    description = "Следующее задание",
                    enabled = canNext,
                    onClick = onNext,
                )
            }
        }
    }
}

@Composable
private fun NavArrow(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val container by animateColorAsState(
        targetValue = if (enabled) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = CdzMotion.effectsFastColor(),
        label = "navArrowBg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (enabled) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)
        },
        animationSpec = CdzMotion.effectsFastColor(),
        label = "navArrowFg",
    )
    Surface(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        enabled = enabled,
        shape = CircleShape,
        color = container,
        contentColor = contentColor,
        modifier = Modifier
            .size(44.dp)
            .semantics { contentDescription = description },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}