package com.telesync.wifi.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.telesync.wifi.ui.theme.TeleSyncThemeTokens

@Composable
fun CloudRow(
    icon: ImageVector,
    title: String,
    detail: String,
    onClick: () -> Unit,
    highlighted: Boolean = false,
    trailing: (@Composable () -> Unit)? = null
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (highlighted) c.bgSubtle else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = if (highlighted) 12.dp else 0.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Box(Modifier.size(40.dp).background(c.brandTint, RoundedCornerShape(13.dp)), Alignment.Center) {
            Icon(icon, null, Modifier.size(21.dp), tint = c.brandPrimary)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = if (highlighted) c.brandPrimary else c.textPrimary, style = ty.titleRow)
            Text(detail, color = c.textSecondary, style = ty.labelCaption, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) trailing()
        else Icon(Icons.Rounded.ChevronRight, null, Modifier.size(19.dp), tint = c.textSecondary)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudSheet(
    title: String, dismiss: () -> Unit, action: String? = null, enabled: Boolean = true,
    confirm: () -> Unit = {}, content: @Composable ColumnScope.() -> Unit
) {
    val c = TeleSyncThemeTokens.colors
    val ty = TeleSyncThemeTokens.typography
    ModalBottomSheet(onDismissRequest = dismiss, containerColor = c.bgSurface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = { SheetDragHandle() }) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
            .padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = ty.headingScreen, color = c.textPrimary)
                IconButton(onClick = dismiss) { Icon(Icons.Rounded.Close, "Cancel", tint = c.textSecondary) }
            }
            Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp), content = content)
            if (action != null) {
                Button(onClick = confirm, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.brandPrimary, contentColor = c.textInverse)) {
                    Text(action, style = ty.titleRow)
                }
            }
        }
    }
}

@Composable
fun BackupCardGradient(modifier: Modifier = Modifier) {
    val dark = TeleSyncThemeTokens.colors.isDark
    val base = if (dark) Color(0xFF102039) else Color(0xFFE6FAFF)
    val end = if (dark) Color(0xFF132C47) else Color(0xFFC9EAFF)
    val blue = if (dark) Color(0xFF233F72) else Color(0xFFA9C6FF)
    val turquoise = if (dark) Color(0xFF135457) else Color(0xFF91EAE6)

    Canvas(modifier) {
        // Project the card onto the 120-degree gradient axis, even when text changes its height.
        val axis = Offset(.8660254f, .5f)
        val half = axis * ((size.width * axis.x + size.height * axis.y) / 2f)
        drawRect(Brush.linearGradient(listOf(base, end), center - half, center + half))

        fun accent(color: Color, origin: Offset, width: Float, height: Float) {
            val radius = size.width * width
            val brush = Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), origin, radius)
            scale(1f, size.height * height / radius, origin) {
                drawCircle(brush, radius, origin)
            }
        }

        accent(blue, Offset(size.width, size.height), .85f * .85f, 1.20f * .85f)
        accent(turquoise, Offset(size.width * .96f, 0f), .87f * .75f, 1.10f * .75f)
    }
}

private fun path(data: String): Path = PathParser().parsePathString(data).toPath()

private val folderBack = path("M17 34q-1-7 6-8l20-3 10 7 40-5q7-1 8 6l4 40q1 7-6 8L34 88q-8 1-9-6z")
private val folderFront = path("M22 49q0-6 6-6l74-3q7 0 5 7l-5 29q-1 6-7 7l-61 4q-7 0-8-6Z")
private val cloud = path("M54 72a7 7 0 0 1-1-14 10 10 0 0 1 19 0 7 7 0 0 1-1 14z")
private val up = path("M62 74V60l-5 5m5-5 5 5")
private val photo = path("M46 13L96 21L91 57L41 51Z")

@Composable
fun FolderArt() {
    Canvas(Modifier.size(104.dp, 90.dp)) {
        scale(size.width/123f, size.height/106f, Offset.Zero) {
            drawCircle(Color(0x297CCAFF), 45f, Offset(68f,53f))
            drawPath(folderBack, Color(0xFF0E63D0))
            drawPath(photo, Color.White)
            scale(.83f,.8f,Offset(68f,35f)) { drawPath(photo, Color(0xFF96DCFF)) }
            drawCircle(Color(0xFFFFE2A0), 5f, Offset(78f,31f))
            drawPath(folderFront, Brush.linearGradient(listOf(Color(0xFF58C3FF),Color(0xFF0A64DE)), Offset(22f,40f), Offset(83f,87f)))
            drawPath(cloud,Color.White)
            drawPath(up,Color(0xFF278BEE),style=androidx.compose.ui.graphics.drawscope.Stroke(2.6f))
        }
    }
}

