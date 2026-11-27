package com.sushil.gcamclone

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Color.Black,
                surface = Color(0xFF202124),
                onSurface = Color.White
            )) {
                GCamRoot()
            }
        }
    }
}

@Composable
private fun GCamRoot() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val permissions = remember {
        buildList {
            add(Manifest.permission.CAMERA)
            if (Build.VERSION.SDK_INT <= 28) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }
    var hasPermission by remember {
        mutableStateOf(permissions.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        })
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasPermission = permissions.all { permission ->
            result[permission] == true ||
                ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        }
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(permissions.toTypedArray())
    }

    if (hasPermission) {
        CameraScreen()
    } else {
        PermissionScreen { permissionLauncher.launch(permissions.toTypedArray()) }
    }
}

@Composable
private fun PermissionScreen(onGrant: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize().background(Color.Black).padding(28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Camera permission required", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            Text(
                "GCam Kotlin needs camera access to show the live viewfinder and capture photos.",
                color = Color.LightGray,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(22.dp))
            Surface(
                color = Color(0xFFE8EAED),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.clickable(onClick = onGrant)
            ) {
                Text("Grant permission", color = Color.Black, modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
            }
        }
    }
}

@Composable
private fun CameraScreen() {
    var previewView by remember { mutableStateOf<Camera2PreviewView?>(null) }
    var frontCamera by remember { mutableStateOf(false) }
    var flashEnabled by remember { mutableStateOf(false) }
    var selectedZoom by remember { mutableStateOf(1f) }
    var selectedMode by remember { mutableStateOf("Camera") }
    var showQuickSettings by remember { mutableStateOf(false) }
    var timerEnabled by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("HDR+ · Auto") }

    DisposableEffect(Unit) {
        onDispose { previewView?.release() }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx -> Camera2PreviewView(ctx).also { previewView = it } },
            update = { view ->
                view.configure(
                    frontFacing = frontCamera,
                    zoomRatio = selectedZoom,
                    flashEnabled = flashEnabled
                )
            },
            modifier = Modifier.fillMaxSize()
        )

        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RoundControl(
                        label = if (flashEnabled) "⚡ On" else "⚡ Auto",
                        selected = flashEnabled,
                        onClick = { flashEnabled = !flashEnabled }
                    )
                    RoundControl(label = "HDR+", selected = true, onClick = { statusMessage = "HDR+ · native pipeline pending" })
                    RoundControl(
                        label = if (timerEnabled) "3s" else "Timer",
                        selected = timerEnabled,
                        onClick = {
                            timerEnabled = !timerEnabled
                            statusMessage = if (timerEnabled) "3 second timer selected" else "Timer off"
                        }
                    )
                    RoundControl(label = "⋮", selected = false, onClick = { showQuickSettings = !showQuickSettings })
                }

                if (showQuickSettings) {
                    Surface(
                        color = Color(0xE6202124),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.align(Alignment.End).padding(top = 8.dp).width(210.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Quick settings", color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text("Flash: ${if (flashEnabled) "On" else "Auto"}", color = Color.LightGray)
                            Text("Timer: ${if (timerEnabled) "3 seconds" else "Off"}", color = Color.LightGray)
                            Text("HDR+: Auto (UI only)", color = Color.LightGray)
                        }
                    }
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    statusMessage,
                    color = Color.White.copy(alpha = 0.88f),
                    fontSize = 12.sp,
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.34f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(1f, 2f, 4f).forEach { zoom ->
                        ZoomChip(
                            label = "${zoom}x",
                            selected = selectedZoom == zoom,
                            onClick = {
                                selectedZoom = zoom
                                statusMessage = "Zoom ${zoom}x"
                            }
                        )
                        Spacer(Modifier.width(9.dp))
                    }
                }

                Spacer(Modifier.height(18.dp))

                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf("Night Sight", "Portrait", "Camera", "Video").forEach { mode ->
                        Text(
                            text = mode,
                            color = if (selectedMode == mode) Color.White else Color.White.copy(alpha = 0.68f),
                            fontSize = if (selectedMode == mode) 15.sp else 14.sp,
                            fontWeight = if (selectedMode == mode) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier
                                .clickable {
                                    selectedMode = mode
                                    statusMessage = when (mode) {
                                        "Camera" -> "HDR+ · Auto"
                                        "Video" -> "Video recorder not migrated yet"
                                        else -> "$mode selected · processing pipeline pending"
                                    }
                                }
                                .padding(horizontal = 13.dp, vertical = 8.dp)
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RoundControl(label = "▣", selected = false, onClick = { statusMessage = "Gallery integration is pending" })
                    Surface(
                        shape = CircleShape,
                        color = Color.White,
                        modifier = Modifier.size(76.dp).clickable {
                            if (selectedMode == "Video") {
                                statusMessage = "Video recording engine is not connected yet"
                            } else {
                                statusMessage = "Capturing…"
                                previewView?.takePicture { saved ->
                                    statusMessage = if (saved) "Photo saved to DCIM/GCam Kotlin" else "Capture failed — check camera permission"
                                }
                            }
                        }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Surface(shape = CircleShape, color = Color.White, modifier = Modifier.size(64.dp)) {}
                        }
                    }
                    RoundControl(
                        label = "↻",
                        selected = false,
                        onClick = {
                            frontCamera = !frontCamera
                            statusMessage = if (frontCamera) "Front camera" else "Back camera"
                        }
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun RoundControl(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = CircleShape,
        color = if (selected) Color(0xFF5F6368).copy(alpha = 0.82f) else Color.Black.copy(alpha = 0.38f),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun ZoomChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = CircleShape,
        color = if (selected) Color(0xFFF1F3F4) else Color.Black.copy(alpha = 0.40f),
        modifier = Modifier.size(44.dp).clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                label,
                color = if (selected) Color(0xFF202124) else Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
