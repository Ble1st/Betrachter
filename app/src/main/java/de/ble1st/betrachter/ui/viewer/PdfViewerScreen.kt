package de.ble1st.betrachter.ui.viewer

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.ble1st.betrachter.R
import de.ble1st.betrachter.pdf.PageSize
import de.ble1st.betrachter.pdf.PdfMath

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(uri: Uri, onBack: () -> Unit) {
    val application = LocalContext.current.applicationContext as android.app.Application
    val viewModel: PdfViewerViewModel = viewModel(factory = PdfViewerViewModel.Factory(application, uri))
    // Bei bereits offenem Viewer wird für ein weiteres Dokument (onNewIntent) derselbe
    // NavBackStackEntry und damit dieselbe ViewModel-Instanz wiederverwendet – die obige Factory-Uri
    // greift dann nicht mehr. open() erkennt eine geänderte uri und lädt explizit neu.
    androidx.compose.runtime.LaunchedEffect(uri) { viewModel.open(uri) }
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
                is PdfViewerState.Error -> Text(
                    text = if (current.message == PdfViewerViewModel.PASSWORD_ERROR) {
                        stringResource(R.string.viewer_error_password)
                    } else {
                        stringResource(R.string.viewer_error_open)
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(24.dp),
                )
                is PdfViewerState.Ready -> PdfPages(viewModel, current.pageCount)
            }
        }
    }

    if (showInfo) {
        InfoDialog(onDismiss = { showInfo = false })
    }
}

@Suppress("DEPRECATION")
@Composable
private fun PdfPages(viewModel: PdfViewerViewModel, pageCount: Int) {
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transformableState = rememberTransformableState { zoomChange, panChange, _ ->
        scale = PdfMath.clampZoom(scale * zoomChange)
        offset += panChange
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val columnWidthPx = with(density) { maxWidth.roundToPx() }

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
            contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp),
        ) {
            items(pageCount) { index ->
                PdfPageItem(viewModel = viewModel, index = index, targetWidthPx = columnWidthPx)
            }
        }
    }
}

private const val DEFAULT_ASPECT_RATIO = 1f / 1.4142f

@Composable
private fun PdfPageItem(viewModel: PdfViewerViewModel, index: Int, targetWidthPx: Int) {
    var size by remember(index) { mutableStateOf<PageSize?>(null) }
    var bitmap by remember(index) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(index) { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(index, targetWidthPx) {
        failed = false
        try {
            size = viewModel.pageSize(index)
            bitmap = viewModel.renderedPage(index, targetWidthPx)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Unplausible Seitenmaße oder ein Renderfehler dürfen nur diese eine Seite betreffen,
            // nicht den gesamten Viewer zum Absturz bringen.
            android.util.Log.w("PdfViewerScreen", "Seite $index konnte nicht gerendert werden", e)
            failed = true
        }
    }

    // heightPt ist durch PdfMath/PdfPageRenderer bereits auf > 0 geprüft; die Null-Prüfung hier ist
    // eine zusätzliche Absicherung gegen Division durch 0, falls sich das je ändert.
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
            failed -> Text(
                text = stringResource(R.string.viewer_page_error),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(16.dp),
            )
            currentBitmap != null -> androidx.compose.foundation.Image(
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
