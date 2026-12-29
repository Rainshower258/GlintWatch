package com.glintwatch.ui

import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.glintwatch.R
import com.glintwatch.core.GlintDetector
import com.glintwatch.core.Severity
import com.glintwatch.i18n.msg
import com.glintwatch.scan.IrScanner

/** 显示相机预览、光点分布、检测灵敏度和曝光控制。 */
@Composable
fun IrScreen(
    st: IrScanner.IrState,
    onToggle: () -> Unit,
    onMode: (IrScanner.Mode) -> Unit,
    onGain: (Float) -> Unit,
    onSensitivity: (GlintDetector.Sensitivity) -> Unit,
    texRef: (SurfaceTexture) -> Unit,
    texGone: () -> Unit,
) {
    var showAdvanced by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth()) {
        // 取景窗 + 悬浮模式切换
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(msg(R.string.camera_ir_and_lens_check), color = Sh.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (st.mode == IrScanner.Mode.GLINT) msg(R.string.camera_reflection_hint)
                        else msg(R.string.camera_ir_hint),
                        color = Sh.Dim,
                        fontSize = 11.sp,
                    )
                }
                Spacer(Modifier.width(8.dp))
                if (st.running) {
                    GlassSecondaryButton(msg(R.string.module_stop)) { onToggle() }
                } else {
                    GlassPrimaryButton(msg(R.string.camera_start_camera)) { onToggle() }
                }
            }
            if (!st.available) {
                Spacer(Modifier.height(6.dp))
                Text(st.unavailableReason?.render() ?: msg(R.string.camera_unavailable), color = Sh.of(Severity.HIGH), fontSize = 11.sp)
            }
            Spacer(Modifier.height(10.dp))

            val previewShape = RoundedCornerShape(22.dp)
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .clip(previewShape)
                    .background(Color(0xFF06090F))
                    .border(1.dp, Sh.GlassBorder, previewShape),
                contentAlignment = Alignment.Center,
            ) {
                if (st.running) {
                    AndroidView(
                        modifier = Modifier.fillMaxWidth().aspectRatio(4f / 3f),
                        factory = { ctx ->
                            TextureView(ctx).apply {
                                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                    override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) {
                                        texRef(s)
                                    }

                                    override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) = Unit
                                    override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean {
                                        texGone()
                                        return true
                                    }

                                    override fun onSurfaceTextureUpdated(s: SurfaceTexture) = Unit
                                }
                            }
                        },
                    )
                } else {
                    Text(msg(R.string.camera_tap_start_camera_to_begin), color = Sh.Dim, fontSize = 12.sp)
                }

                // 顶部柔和状态胶囊
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(PillShape)
                        .background(
                            when {
                                st.alert -> Sh.of(Severity.CRITICAL).copy(alpha = 0.80f)
                                st.overexposed -> Sh.of(Severity.MEDIUM).copy(alpha = 0.85f)
                                else -> Color(0xAA0C121D)
                            },
                        )
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        when {
                            st.alert && st.mode == IrScanner.Mode.GLINT -> msg(R.string.camera_reflection_contrast, st.contrast)
                            st.alert -> msg(R.string.camera_possible_ir_light_peak, st.maxBlock)
                            st.overexposed -> msg(R.string.camera_overexposed)
                            else -> st.status
                        },
                        color = if (st.overexposed) Color(0xFF0A0F17) else Sh.Text,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }

                // 底部悬浮玻璃模式切换条
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(8.dp)
                        .clip(PillShape)
                        .background(Color(0xC00C121D))
                        .border(1.dp, Sh.GlassBorder, PillShape)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(
                        IrScanner.Mode.IR_FRONT to msg(R.string.camera_front_ir),
                        IrScanner.Mode.IR_BACK to msg(R.string.camera_rear_ir),
                        IrScanner.Mode.GLINT to msg(R.string.mode_flashlight),
                    ).forEach { (m, label) ->
                        val sel = st.mode == m
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(PillShape)
                                .background(if (sel) Color(0x30FFFFFF) else Color.Transparent)
                                .clickable { onMode(m) }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                label,
                                color = if (sel) Sh.Text else Sh.Dim,
                                fontSize = 11.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }
        }

        // 灵敏度 + 迷你 16×12 热点图并排卡片
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(msg(R.string.camera_sensitivity), color = Sh.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    GlintDetector.Sensitivity.values().forEach { s ->
                        val on = st.sensitivity == s
                        Text(
                            s.label,
                            color = if (on) Sh.PrimaryBtnText else Sh.Dim,
                            fontSize = 11.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier
                                .clip(PillShape)
                                .background(if (on) Sh.PrimaryBtn else Color(0x14FFFFFF))
                                .clickable { onSensitivity(s) }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 迷你 16×12 传感器热点图
                val cols = IrScanner.GRID_COLS
                val rows = IrScanner.GRID_ROWS
                Canvas(
                    Modifier
                        .width(124.dp)
                        .aspectRatio(cols.toFloat() / rows.toFloat())
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF070B12))
                        .border(1.dp, Sh.GlassBorder, RoundedCornerShape(14.dp)),
                ) {
                    val cw = size.width / cols
                    val ch = size.height / rows
                    val grid = st.grid
                    if (grid.size == cols * rows) {
                        for (i in grid.indices) {
                            val v = grid[i]
                            val bx = i % cols
                            val by = i / cols
                            val f = (v / 255f).coerceIn(0f, 1f)
                            drawRect(
                                color = Color(
                                    red = (f * 0.92f).coerceIn(0f, 1f),
                                    green = (f * f * 0.78f).coerceIn(0f, 1f),
                                    blue = (f * f * f * 0.55f).coerceIn(0f, 1f),
                                    alpha = 1f,
                                ),
                                topLeft = Offset(bx * cw, by * ch),
                                size = Size((cw - 0.8f).coerceAtLeast(1f), (ch - 0.8f).coerceAtLeast(1f)),
                            )
                        }
                    }
                    if (st.alert) {
                        st.hotSpots.firstOrNull()?.let { hs ->
                            drawRect(
                                color = Sh.Text,
                                topLeft = Offset(hs.nx * size.width - cw / 2, hs.ny * size.height - ch / 2),
                                size = Size(cw, ch),
                                style = Stroke(width = 2.5f),
                            )
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (st.alert) msg(R.string.camera_hotspot_hint) else msg(R.string.brightness_grid),
                        color = if (st.alert) Sh.of(Severity.HIGH) else Sh.Text,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        msg(R.string.camera_peak_background_contrast, st.maxBlock, st.medianBlock, st.contrast),
                        color = Sh.Dim,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        "ISO ${st.iso} · ${if (st.gain <= 0.01f) msg(R.string.camera_auto_exposure) else "%.0f ms".format(st.exposureMs)} · %.0f fps".format(st.fps),
                        color = Sh.Dim,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }

        // 默认折叠手动曝光设置。
        SectionCard {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { showAdvanced = !showAdvanced },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(msg(R.string.camera_advanced_exposure_and_gain), color = Sh.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Text(if (showAdvanced) msg(R.string.home_collapse) else msg(R.string.home_expand), color = Sh.Dim, fontSize = 11.sp)
            }
            if (showAdvanced) {
                Spacer(Modifier.height(8.dp))
                Text(
                    msg(R.string.camera_gain_hint),
                    color = Sh.Dim,
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(msg(R.string.camera_auto), color = Sh.Dim, fontSize = 10.sp)
                    Slider(
                        value = st.gain,
                        onValueChange = onGain,
                        colors = SliderDefaults.colors(thumbColor = Sh.PrimaryBtn, activeTrackColor = Sh.Accent),
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    )
                    Text(msg(R.string.camera_longest_exposure), color = Sh.Dim, fontSize = 10.sp)
                }
            }
        }

        Spacer(Modifier.height(92.dp))
    }
}
