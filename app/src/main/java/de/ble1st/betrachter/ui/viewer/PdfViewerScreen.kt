package de.ble1st.betrachter.ui.viewer

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.ble1st.betrachter.R
import de.ble1st.betrachter.pdf.PageSize
import de.ble1st.betrachter.pdf.PdfMath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Wartezeit nach dem Ende einer Zoom-Geste, bevor in höherer Auflösung neu gerendert wird. */
private const val ZOOM_RENDER_DELAY_MS = 300L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(uri: Uri, onBack: () -> Unit) {
    val application = LocalContext.current.applicationContext as android.app.Application
    val viewModel: PdfViewerViewModel = viewModel(factory = PdfViewerViewModel.Factory(application, uri))
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showInfo by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text((state as? PdfViewerState.Ready)?.displayName.orEmpty()) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.viewer_back))
                    }
                },
                actions = {
                    IconButton(onClick = { showInfo = true }) {
                        Icon(Icons.Filled.Info, contentDescription = stringResource(R.string.recent_info))
                    }
                },
            )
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
                is PdfViewerState.Ready -> PdfPages(viewModel, current.pageCount)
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
    // Bewusst remember statt rememberSaveable: das Passwort soll nicht im gespeicherten
    // Activity-Zustand landen, der auf den Datenträger geschrieben werden kann.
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
private fun PdfPages(viewModel: PdfViewerViewModel, pageCount: Int) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transformableState = rememberTransformableState { zoomChange, panChange, _ ->
        scale = PdfMath.clampZoom(scale * zoomChange)
        offset += panChange
    }

    // Während der Geste wird nur die vorhandene Bitmap skaliert; erst wenn der Zoom kurz ruht,
    // rendern die sichtbaren Seiten in passender Auflösung neu (LaunchedEffect bricht die
    // Wartezeit bei jeder neuen Zoomstufe ab).
    var renderZoom by remember { mutableFloatStateOf(1f) }
    val quantizedZoom = PdfMath.quantizeZoom(scale)
    LaunchedEffect(quantizedZoom) {
        delay(ZOOM_RENDER_DELAY_MS)
        renderZoom = quantizedZoom
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val columnWidthPx = with(density) { maxWidth.roundToPx() }
        val targetWidthPx = PdfMath.zoomedTargetWidthPx(columnWidthPx, renderZoom)

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y,
                )
                .transformable(transformableState),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(8.dp),
        ) {
            items(pageCount) { index ->
                PdfPageItem(viewModel = viewModel, index = index, targetWidthPx = targetWidthPx)
            }
        }
    }
}

private const val DEFAULT_ASPECT_RATIO = 1f / 1.4142f

@Composable
private fun PdfPageItem(viewModel: PdfViewerViewModel, index: Int, targetWidthPx: Int) {
    var size by remember(index) { mutableStateOf<PageSize?>(null) }
    // Bleibt beim Neurendern in anderer Auflösung stehen, bis die neue Bitmap da ist.
    var bitmap by remember(index) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(index) { mutableStateOf(false) }

    LaunchedEffect(index, targetWidthPx) {
        failed = false
        try {
            size = viewModel.pageSize(index)
            bitmap = viewModel.renderedPage(index, targetWidthPx)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Unplausible Seitenmaße oder ein Renderfehler dürfen nur diese eine Seite betreffen.
            android.util.Log.w("PdfViewerScreen", "Seite $index konnte nicht gerendert werden", e)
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
            currentBitmap != null -> Image(
                bitmap = currentBitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
            )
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
