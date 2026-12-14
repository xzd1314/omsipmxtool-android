// SPDX-License-Identifier: AGPL-3.0-only
package top.xzd1314.omsimod.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun SectionCard(
    title: String,
    iconRes: Int,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    trailing: @Composable (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            Modifier
                .padding(horizontal = 20.dp, vertical = 18.dp)
                .animateContentSize(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = CircleShape,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(iconRes),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (supporting != null) {
                        Text(
                            supporting,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                trailing?.invoke()
            }
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

enum class BannerSeverity { NEUTRAL, WARNING, ERROR, SUCCESS }

@Composable
fun StatusBanner(
    text: String,
    severity: BannerSeverity,
    modifier: Modifier = Modifier,
    title: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val container = when (severity) {
        BannerSeverity.NEUTRAL -> scheme.surfaceContainerHighest
        BannerSeverity.WARNING -> scheme.tertiaryContainer
        BannerSeverity.ERROR -> scheme.errorContainer
        BannerSeverity.SUCCESS -> scheme.primaryContainer
    }
    val onContainer = when (severity) {
        BannerSeverity.NEUTRAL -> scheme.onSurface
        BannerSeverity.WARNING -> scheme.onTertiaryContainer
        BannerSeverity.ERROR -> scheme.onErrorContainer
        BannerSeverity.SUCCESS -> scheme.onPrimaryContainer
    }
    Surface(color = container, shape = MaterialTheme.shapes.medium, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Icon(
                painter = painterResource(
                    when (severity) {
                        BannerSeverity.ERROR -> top.xzd1314.omsimod.R.drawable.ic_error
                        BannerSeverity.SUCCESS -> top.xzd1314.omsimod.R.drawable.ic_check_circle
                        BannerSeverity.WARNING -> top.xzd1314.omsimod.R.drawable.ic_warning
                        BannerSeverity.NEUTRAL -> top.xzd1314.omsimod.R.drawable.ic_info
                    },
                ),
                contentDescription = null,
                tint = onContainer,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column {
                if (title != null) {
                    Text(title, style = MaterialTheme.typography.titleSmall, color = onContainer)
                    Spacer(Modifier.height(4.dp))
                }
                Text(text, style = MaterialTheme.typography.bodyMedium, color = onContainer)
            }
        }
    }
}

@Composable
fun KeyValueRow(label: String, value: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

data class PreviewBone(val name: String, val parent: Int, val x: Float, val y: Float, val z: Float)

/**
 * Lightweight bone preview: orthographic projection of the PMX skeleton.
 * The desktop tool's rule applies here too – no textures, no physics, no
 * animation; it only shows the rest skeleton and parent links.
 */
@Composable
fun BonePreview(
    bones: List<PreviewBone>,
    highlight: Set<String>,
    modifier: Modifier = Modifier,
) {
    var yaw by remember { mutableFloatStateOf(0.6f) }
    var pitch by remember { mutableFloatStateOf(-0.25f) }
    val scheme = MaterialTheme.colorScheme
    val boneColor = scheme.outlineVariant
    val highlightColor = scheme.tertiary
    val jointColor = scheme.primary

    val bounds = remember(bones) {
        if (bones.isEmpty()) null else {
            var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
            var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
            for (bone in bones) {
                if (bone.x < minX) minX = bone.x
                if (bone.x > maxX) maxX = bone.x
                if (bone.y < minY) minY = bone.y
                if (bone.y > maxY) maxY = bone.y
            }
            floatArrayOf(minX, maxX, minY, maxY)
        }
    }

    Box(
        modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.shapes.medium)
            .pointerInput(Unit) {
                detectDragGestures { change, drag ->
                    change.consume()
                    yaw += drag.x / 240f
                    pitch = (pitch + drag.y / 300f).coerceIn(-1.2f, 1.2f)
                }
            },
    ) {
        if (bones.isEmpty() || bounds == null) {
            Text(
                "选择 PMX 后显示骨骼预览",
                modifier = Modifier.align(Alignment.Center),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Canvas(Modifier.fillMaxWidth().height(220.dp).padding(12.dp)) {
                val width = size.width
                val height = size.height
                val spanX = (bounds[1] - bounds[0]).coerceAtLeast(0.001f)
                val spanY = (bounds[3] - bounds[2]).coerceAtLeast(0.001f)
                val span = maxOf(spanX, spanY)
                val scale = minOf(width, height) / span * 0.85f
                val cx = (bounds[0] + bounds[1]) / 2f
                val cy = (bounds[2] + bounds[3]) / 2f
                fun project(index: Int): Offset {
                    val bone = bones[index]
                    val dx = (bone.x - cx) * scale
                    val dy = (bone.y - cy) * scale
                    val rotatedX = dx * cos(yaw) - bone.z * scale * sin(yaw)
                    val worldY = dy
                    val projectedY = worldY * cos(pitch) - (dx * sin(yaw) + bone.z * scale * cos(yaw)) * sin(pitch)
                    return Offset(width / 2f + rotatedX, height / 2f - projectedY)
                }
                for (index in bones.indices) {
                    val parent = bones[index].parent
                    if (parent < 0 || parent >= bones.size) continue
                    val highlighted = bones[index].name in highlight || bones[parent].name in highlight
                    drawLine(
                        color = if (highlighted) highlightColor else boneColor,
                        start = project(parent),
                        end = project(index),
                        strokeWidth = if (highlighted) 3f else 1.5f,
                    )
                }
                for (index in bones.indices) {
                    val highlighted = bones[index].name in highlight
                    drawCircle(
                        color = if (highlighted) highlightColor else jointColor,
                        radius = if (highlighted) 5f else 2.5f,
                        center = project(index),
                        style = if (highlighted) Stroke(width = 3f) else androidx.compose.ui.graphics.drawscope.Fill,
                    )
                }
            }
            Text(
                "拖动旋转 · 仅显示骨骼与父子连线",
                modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun StatChip(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.small,
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(value, style = MaterialTheme.typography.titleSmall)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}