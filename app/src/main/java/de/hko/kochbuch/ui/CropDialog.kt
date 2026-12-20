package de.hko.kochbuch.ui

import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import de.hko.kochbuch.data.ImageStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

private enum class DragMode { NONE, MOVE, TL, TR, BL, BR }

/** Foto zuschneiden und drehen (Vollbild). Liefert eine neue Bilddatei zurück. */
@Composable
fun CropScreen(source: Uri, onDismiss: () -> Unit, onCropped: (Uri) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    // Ausschnitt relativ zum Bild (0..1)
    var crop by remember { mutableStateOf(Rect(0.04f, 0.04f, 0.96f, 0.96f)) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(source) {
        bitmap = runCatching {
            withContext(Dispatchers.IO) { ImageStore.decodeScaled(context, source, 2400) }
        }.onFailure { error = it.message }.getOrNull()
    }

    BackHandler(onBack = onDismiss)
    run {
        Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
            Text(
                "Ecken ziehen zum Zuschneiden, Rahmen verschieben zum Bewegen",
                color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
            )
            Box(
                Modifier.weight(1f).fillMaxWidth().padding(16.dp).onSizeChanged { boxSize = it },
                contentAlignment = Alignment.Center,
            ) {
                val bmp = bitmap
                if (bmp == null) {
                    if (error != null) Text(error!!, color = Color.White) else CircularProgressIndicator()
                } else {
                    val image = remember(bmp) { bmp.asImageBitmap() }
                    // Wo liegt das Bild im Rahmen?
                    val scale = if (boxSize.width == 0) 1f else
                        min(boxSize.width.toFloat() / bmp.width, boxSize.height.toFloat() / bmp.height)
                    val dw = bmp.width * scale
                    val dh = bmp.height * scale
                    val ox = (boxSize.width - dw) / 2f
                    val oy = (boxSize.height - dh) / 2f
                    val handle = with(density) { 36.dp.toPx() }

                    var mode by remember { mutableStateOf(DragMode.NONE) }
                    Canvas(
                        Modifier.fillMaxSize().pointerInput(bmp, boxSize) {
                            detectDragGestures(
                                onDragStart = { p ->
                                    val r = Rect(ox + crop.left * dw, oy + crop.top * dh, ox + crop.right * dw, oy + crop.bottom * dh)
                                    fun near(c: Offset) = abs(p.x - c.x) < handle && abs(p.y - c.y) < handle
                                    mode = when {
                                        near(r.topLeft) -> DragMode.TL
                                        near(r.topRight) -> DragMode.TR
                                        near(r.bottomLeft) -> DragMode.BL
                                        near(r.bottomRight) -> DragMode.BR
                                        r.contains(p) -> DragMode.MOVE
                                        else -> DragMode.NONE
                                    }
                                },
                                onDragEnd = { mode = DragMode.NONE },
                                onDrag = { change, drag ->
                                    change.consume()
                                    val dx = drag.x / dw
                                    val dy = drag.y / dh
                                    val minSize = 0.08f
                                    val c = crop
                                    crop = when (mode) {
                                        DragMode.MOVE -> {
                                            val nx = (c.left + dx).coerceIn(0f, 1f - c.width)
                                            val ny = (c.top + dy).coerceIn(0f, 1f - c.height)
                                            Rect(nx, ny, nx + c.width, ny + c.height)
                                        }
                                        DragMode.TL -> c.copy(
                                            left = (c.left + dx).coerceIn(0f, c.right - minSize),
                                            top = (c.top + dy).coerceIn(0f, c.bottom - minSize),
                                        )
                                        DragMode.TR -> c.copy(
                                            right = (c.right + dx).coerceIn(c.left + minSize, 1f),
                                            top = (c.top + dy).coerceIn(0f, c.bottom - minSize),
                                        )
                                        DragMode.BL -> c.copy(
                                            left = (c.left + dx).coerceIn(0f, c.right - minSize),
                                            bottom = (c.bottom + dy).coerceIn(c.top + minSize, 1f),
                                        )
                                        DragMode.BR -> c.copy(
                                            right = (c.right + dx).coerceIn(c.left + minSize, 1f),
                                            bottom = (c.bottom + dy).coerceIn(c.top + minSize, 1f),
                                        )
                                        DragMode.NONE -> c
                                    }
                                },
                            )
                        },
                    ) {
                        drawImage(
                            image,
                            dstOffset = IntOffset(ox.roundToInt(), oy.roundToInt()),
                            dstSize = IntSize(dw.roundToInt(), dh.roundToInt()),
                        )
                        val r = Rect(ox + crop.left * dw, oy + crop.top * dh, ox + crop.right * dw, oy + crop.bottom * dh)
                        val shade = Color.Black.copy(alpha = 0.55f)
                        // Abdunkeln außerhalb des Ausschnitts
                        drawRect(shade, Offset(ox, oy), Size(dw, r.top - oy))
                        drawRect(shade, Offset(ox, r.bottom), Size(dw, oy + dh - r.bottom))
                        drawRect(shade, Offset(ox, r.top), Size(r.left - ox, r.height))
                        drawRect(shade, Offset(r.right, r.top), Size(ox + dw - r.right, r.height))
                        // Rahmen + Drittel-Linien
                        drawRect(Color.White, r.topLeft, r.size, style = Stroke(width = 2.dp.toPx()))
                        val thin = Color.White.copy(alpha = 0.4f)
                        for (i in 1..2) {
                            val x = r.left + r.width * i / 3
                            val y = r.top + r.height * i / 3
                            drawLine(thin, Offset(x, r.top), Offset(x, r.bottom), 1.dp.toPx())
                            drawLine(thin, Offset(r.left, y), Offset(r.right, y), 1.dp.toPx())
                        }
                        listOf(r.topLeft, r.topRight, r.bottomLeft, r.bottomRight).forEach {
                            drawCircle(Color.White, 9.dp.toPx(), it)
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth()
                    .background(Color(0xFF1E1E1E))
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.6f)),
                ) { Text("Abbrechen") }
                Spacer(Modifier.weight(1f))
                OutlinedButton(
                    onClick = {
                        bitmap?.let { b ->
                            val m = Matrix().apply { postRotate(90f) }
                            bitmap = Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
                            crop = Rect(0.04f, 0.04f, 0.96f, 0.96f)
                        }
                    },
                    enabled = bitmap != null && !saving,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.6f)),
                ) {
                    Icon(Icons.Default.Rotate90DegreesCw, "Drehen", Modifier.size(20.dp))
                }
                Button(onClick = {
                    val b = bitmap
                    if (b != null) saving = true
                    if (b != null) scope.launchSafe {
                        val uri = withContext(Dispatchers.IO) {
                            val x = (crop.left * b.width).roundToInt().coerceIn(0, b.width - 1)
                            val y = (crop.top * b.height).roundToInt().coerceIn(0, b.height - 1)
                            val w = (crop.width * b.width).roundToInt().coerceIn(1, b.width - x)
                            val h = (crop.height * b.height).roundToInt().coerceIn(1, b.height - y)
                            val cropped = Bitmap.createBitmap(b, x, y, w, h)
                            val dir = File(context.cacheDir, "camera").apply { mkdirs() }
                            val file = File(dir, "zuschnitt_${System.currentTimeMillis()}.jpg")
                            FileOutputStream(file).use { cropped.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                            Uri.fromFile(file)
                        }
                        saving = false
                        onCropped(uri)
                    }
                }, enabled = bitmap != null && !saving) {
                    Icon(Icons.Default.Check, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Fertig")
                }
            }
        }
    }
}
