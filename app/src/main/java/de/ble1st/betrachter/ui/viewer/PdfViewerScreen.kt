package de.ble1st.betrachter.ui.viewer

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.ble1st.betrachter.R
import de.ble1st.betrachter.pdf.PageSize
import de.ble1st.betrachter.pdf.PdfMath
import de.ble1st.betrachter.ui.theme.BetrachterTheme
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val ZOOM_RENDER_DELAY_MS = 300L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(uri: Uri, onBack: () -> Unit) {
    val application = LocalContext.current.applicationContext as android.app.Application
    val viewModel: PdfViewerViewModel = viewModel(factory = PdfViewerViewModel.Factory(application, uri))
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showInfo by rememberSaveable { mutableStateOf(false) }

    // Saveable: Drehen oder Fenstergröße ändern (Split-Screen, Foldable) soll Darstellung und
    // Vollbild nicht zurücksetzen.
    var isDarkMode by rememberSaveable { mutableStateOf(false) }
    var immersiveMode by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            AnimatedVisibility(
                visible = !immersiveMode,
                enter = slideInVertically(initialOffsetY = { -it }),
                exit = slideOutVertically(targetOffsetY = { -it })
            ) {
                TopAppBar(
                    title = { Text((state as? PdfViewerState.Ready)?.displayName.orEmpty()) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.viewer_back))
                        }
                    },
                    actions = {
                        IconButton(onClick = { isDarkMode = !isDarkMode }) {
                            // Icon statt Emoji: einheitlich getönt und mit Beschriftung für TalkBack.
                            Icon(
                                if (isDarkMode) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                                contentDescription = stringResource(if (isDarkMode) R.string.viewer_dark_off else R.string.viewer_dark_on),
                            )
                        }
                        IconButton(onClick = { showInfo = true }) {
                            Icon(Icons.Filled.Info, contentDescription = stringResource(R.string.recent_info))
                        }
                    },
                )
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            when (val current = state) {
                is PdfViewerState.Loading -> CircularProgressIndicator()
                is PdfViewerState.PasswordRequired -> PasswordPrompt(
                    wrongPassword = current.wrongPassword,
                    onSubmit = viewModel::submitPassword,
                )
                is PdfViewerState.Error -> ErrorMessage(current.kind, onRetry = viewModel::retry)
                is PdfViewerState.Ready -> PdfPages(
                    viewModel = viewModel,
                    pageCount = current.pageCount,
                    lastViewedPage = current.lastViewedPage,
                    isDarkMode = isDarkMode,
                    immersiveMode = immersiveMode,
                    onToggleImmersive = { immersiveMode = !immersiveMode }
                )
            }
        }
    }

    if (showInfo) {
        InfoDialog(onDismiss = { showInfo = false })
    }
}

@Composable
private fun ErrorMessage(kind: ViewerError, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(
                when (kind) {
                    ViewerError.OPEN -> R.string.viewer_error_open
                    ViewerError.CRASHED -> R.string.viewer_error_crashed
                    ViewerError.TOO_LARGE -> R.string.viewer_error_too_large
                    ViewerError.PASSWORD_UNSUPPORTED -> R.string.viewer_error_password
                },
            ),
            style = MaterialTheme.typography.bodyLarge,
        )
        if (kind == ViewerError.CRASHED) {
            TextButton(onClick = onRetry) { Text(stringResource(R.string.viewer_retry)) }
        }
    }
}

@Composable
private fun PasswordPrompt(wrongPassword: Boolean, onSubmit: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    val submit = { if (password.isNotEmpty()) onSubmit(password) }
    Column(
        modifier = Modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.viewer_password_title), style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text(stringResource(R.string.viewer_password_hint)) },
            singleLine = true,
            isError = wrongPassword,
            supportingText = if (wrongPassword) {
                { Text(stringResource(R.string.viewer_password_wrong)) }
            } else {
                null
            },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { submit() }),
        )
        Button(onClick = submit, enabled = password.isNotEmpty()) {
            Text(stringResource(R.string.viewer_password_open))
        }
    }
}

@Composable
private fun PdfPages(
    viewModel: PdfViewerViewModel, 
    pageCount: Int, 
    lastViewedPage: Int,
    isDarkMode: Boolean,
    immersiveMode: Boolean,
    onToggleImmersive: () -> Unit
) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = lastViewedPage)
    val coroutineScope = rememberCoroutineScope()
    
    LaunchedEffect(lastViewedPage) {
        if (listState.firstVisibleItemIndex != lastViewedPage) {
            listState.scrollToItem(lastViewedPage)
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { page ->
                viewModel.saveLastViewedPage(page)
            }
    }

    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transformableState = rememberTransformableState { zoomChange, panChange, _ ->
        scale = PdfMath.clampZoom(scale * zoomChange)
        offset += panChange
    }

    var renderZoom by remember { mutableFloatStateOf(1f) }
    val quantizedZoom = PdfMath.quantizeZoom(scale)
    LaunchedEffect(quantizedZoom) {
        delay(ZOOM_RENDER_DELAY_MS)
        renderZoom = quantizedZoom
    }

    val nextPageLabel = stringResource(R.string.viewer_action_next_page)
    val previousPageLabel = stringResource(R.string.viewer_action_previous_page)
    val toggleImmersiveLabel = stringResource(R.string.viewer_action_toggle_immersive)
    val counterActionLabel = stringResource(R.string.viewer_page_counter_action)
    val sliderLabel = stringResource(R.string.viewer_page_slider)

    // Auf breiten Fenstern (Tablet quer, Foldable offen) nicht auf volle Breite ziehen: eine
    // Hochformatseite wäre sonst mehrere Bildschirmhöhen lang. Die Renderbreite richtet sich nach
    // der begrenzten Spalte, damit nicht unnötig große Bitmaps entstehen.
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = MAX_PAGE_COLUMN_WIDTH),
    ) {
        val density = LocalDensity.current
        val columnWidthPx = with(density) { maxWidth.roundToPx() }
        val targetWidthPx = PdfMath.zoomedTargetWidthPx(columnWidthPx, renderZoom)

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { onToggleImmersive() },
                        onDoubleTap = { tapOffset ->
                            if (scale > 1f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2f
                            }
                        }
                    )
                }
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y,
                )
                .transformable(transformableState)
                // Tipp-/Doppeltipp-Gesten sind für TalkBack unsichtbar – Blättern und Vollbild daher
                // zusätzlich als Bedienhilfen-Aktionen anbieten.
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction(nextPageLabel) {
                            val next = listState.firstVisibleItemIndex + 1
                            if (next < pageCount) coroutineScope.launch { listState.animateScrollToItem(next) }
                            next < pageCount
                        },
                        CustomAccessibilityAction(previousPageLabel) {
                            val previous = listState.firstVisibleItemIndex - 1
                            if (previous >= 0) coroutineScope.launch { listState.animateScrollToItem(previous) }
                            previous >= 0
                        },
                        CustomAccessibilityAction(toggleImmersiveLabel) {
                            onToggleImmersive()
                            true
                        },
                    )
                },
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(8.dp),
        ) {
            items(count = pageCount, key = { it }) { index ->
                PdfPageItem(
                    viewModel = viewModel,
                    index = index,
                    pageCount = pageCount,
                    targetWidthPx = targetWidthPx,
                    isDarkMode = isDarkMode,
                )
            }
        }
        
        var showScrubber by rememberSaveable { mutableStateOf(false) }
        
        AnimatedVisibility(
            visible = !immersiveMode,
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f),
                shadowElevation = 4.dp
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (showScrubber && pageCount > 1) {
                        Slider(
                            value = listState.firstVisibleItemIndex.toFloat(),
                            onValueChange = { 
                                coroutineScope.launch { listState.scrollToItem(it.roundToInt()) } 
                            },
                            valueRange = 0f..maxOf(0f, (pageCount - 1).toFloat()),
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .width(200.dp)
                                .semantics { contentDescription = sliderLabel }
                        )
                    }
                    Text(
                        text = "${listState.firstVisibleItemIndex + 1} / $pageCount",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier
                            .clickable(onClickLabel = counterActionLabel, role = Role.Button) { showScrubber = !showScrubber }
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                }
            }
        }
    }
}

private const val DEFAULT_ASPECT_RATIO = 1f / 1.4142f

@Composable
private fun PdfPageItem(viewModel: PdfViewerViewModel, index: Int, pageCount: Int, targetWidthPx: Int, isDarkMode: Boolean) {
    var size by remember(index) { mutableStateOf<PageSize?>(null) }
    var bitmap by remember(index) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(index) { mutableStateOf(false) }

    LaunchedEffect(index, targetWidthPx) {
        failed = false
        try {
            size = viewModel.pageSize(index)
            bitmap = viewModel.renderedPage(index, targetWidthPx)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            android.util.Log.w("PdfViewerScreen", "Seite $index konnte nicht gerendert werden", e)
            failed = true
        } catch (e: IllegalArgumentException) {
            android.util.Log.w("PdfViewerScreen", "Seitenmasse fuer $index sind unplausibel", e)
            failed = true
        }
    }

    val ratio = size?.takeIf { it.heightPt > 0 }
        ?.let { it.widthPt.toFloat() / it.heightPt.toFloat() }
        ?: DEFAULT_ASPECT_RATIO

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(ratio),
        contentAlignment = Alignment.Center,
    ) {
        val currentBitmap = bitmap
        when {
            failed && currentBitmap == null -> Text(
                text = stringResource(R.string.viewer_page_error),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(16.dp),
            )
            currentBitmap != null -> {
                val filter = remember(isDarkMode) {
                    if (isDarkMode) {
                        ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
                            -1f, 0f, 0f, 0f, 255f,
                            0f, -1f, 0f, 0f, 255f,
                            0f, 0f, -1f, 0f, 255f,
                            0f, 0f, 0f, 1f, 0f
                        )))
                    } else {
                        null
                    }
                }
                Image(
                    bitmap = currentBitmap.asImageBitmap(),
                    // Die Seite ist nur ein Bild ohne Text (siehe Info-Dialog) – TalkBack kann
                    // wenigstens die Position im Dokument ansagen.
                    contentDescription = stringResource(R.string.viewer_page_description, index + 1, pageCount),
                    modifier = Modifier.fillMaxSize(),
                    colorFilter = filter
                )
            }
            else -> CircularProgressIndicator()
        }
    }
}

@Composable
private fun InfoDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.info_title)) },
        text = { Text(stringResource(R.string.info_body)) },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.info_close)) }
        },
    )
}

private val MAX_PAGE_COLUMN_WIDTH = 900.dp

@Preview(showBackground = true)
@Composable
private fun ErrorMessagePreview() {
    BetrachterTheme(dynamicColor = false) {
        ErrorMessage(kind = ViewerError.CRASHED, onRetry = {})
    }
}

@Preview(showBackground = true)
@Composable
private fun PasswordPromptPreview() {
    BetrachterTheme(dynamicColor = false) {
        PasswordPrompt(wrongPassword = true, onSubmit = {})
    }
}
