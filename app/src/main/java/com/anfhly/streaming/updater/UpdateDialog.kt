package com.anfhly.streaming.updater

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.anfhly.streaming.ui.theme.AnfhlyColors

/**
 * Diálogo de actualización moderno estilo Netflix para Android TV.
 *
 * Muestra el changelog en forma de lista, un botón principal rojo con foco
 * inicial y una barra de progreso integrada mientras se descarga la nueva
 * versión. Diseñado para navegación con mando (D-pad).
 */
@Composable
fun UpdateDialog(
    updateInfo: UpdateManager.UpdateInfo,
    downloadProgress: Int?,
    downloadError: String?,
    onUpdating: () -> Unit,
    onDismiss: () -> Unit
) {
    val downloading = downloadProgress != null
    val progressValue = downloadProgress ?: 0

    Dialog(
        onDismissRequest = { if (!downloading) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        // Changelog: cada línea del manifiesto como un punto de la lista
        val changelogLines = remember(updateInfo.changelog) {
            updateInfo.changelog
                .lines()
                .map { it.trim().removePrefix("- ").removePrefix("• ").trim() }
                .filter { it.isNotEmpty() }
                .take(8)
        }
        val updateButtonFocus = remember { FocusRequester() }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(48.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth(0.82f)
                    .clip(RoundedCornerShape(28.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF161616), Color(0xFF0A0A0A))
                        )
                    )
                    .padding(36.dp)
            ) {
                // Cabecera: icono en degradado rojo + títulos
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(Color.White, Color(0xFFCFCFCF))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.SystemUpdate,
                            contentDescription = null,
                            tint = Color(0xFF111111),
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(18.dp))
                    Column {
                        Text(
                            text = "Nueva versión disponible",
                            color = AnfhlyColors.textSecondary,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "Anfhly TV v${updateInfo.versionName}",
                            color = Color.White,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Lista de novedades
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 240.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White.copy(alpha = 0.05f))
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = "QUÉ HAY DE NUEVO",
                        color = AnfhlyColors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.2.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    changelogLines.forEach { line ->
                        Row(modifier = Modifier.padding(bottom = 10.dp)) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 7.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.85f))
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = line,
                                color = Color(0xFFDDDDDD),
                                fontSize = 15.sp,
                                lineHeight = 21.sp
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(26.dp))

                when {
                    // Estado de error: mensaje + reintentar / cerrar
                    downloadError != null -> {
                        Text(
                            text = downloadError,
                            color = Color(0xFFCCCCCC),
                            fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            DialogButton(text = "Cerrar", primary = false, onClick = onDismiss)
                            Spacer(modifier = Modifier.width(14.dp))
                            DialogButton(
                                text = "Reintentar",
                                primary = true,
                                onClick = onUpdating,
                                focusRequester = updateButtonFocus
                            )
                        }
                    }

                    // Descarga en curso: barra de progreso integrada
                    downloading -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Descargando actualización...",
                                color = Color.White,
                                fontSize = 15.sp
                            )
                            Text(
                                text = "$progressValue%",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = progressValue / 100f,
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.15f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                    }

                    // Estado inicial: botones
                    else -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            DialogButton(text = "Más tarde", primary = false, onClick = onDismiss)
                            Spacer(modifier = Modifier.width(14.dp))
                            DialogButton(
                                text = "Actualizar ahora",
                                primary = true,
                                onClick = onUpdating,
                                focusRequester = updateButtonFocus
                            )
                        }
                    }
                }
            }
        }

        // Foco inicial en el botón principal para navegar con el mando
        LaunchedEffect(Unit) {
            try {
                updateButtonFocus.requestFocus()
            } catch (_: Exception) {
                // ignore
            }
        }
    }
}

/**
 * Botón del diálogo con efecto de foco para TV: escala suave y borde blanco.
 */
@Composable
private fun DialogButton(
    text: String,
    primary: Boolean,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = tween(150),
        label = "dialogBtnScale"
    )

    val baseModifier = if (focusRequester != null) {
        Modifier.focusRequester(focusRequester)
    } else {
        Modifier
    }

    Box(
        modifier = baseModifier
            .onFocusChanged { focused = it.isFocused }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(50))
            .background(
                when {
                    focused -> Color.White
                    primary -> Color(0xFFD9D9D9)
                    else -> Color(0xFF2A2A2A)
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 30.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (focused || primary) Color(0xFF111111) else Color.White,
            fontSize = 16.sp,
            fontWeight = if (primary) FontWeight.Bold else FontWeight.Medium
        )
    }
}
