package com.autodoomscroller.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.autodoomscroller.AppGraph
import com.autodoomscroller.export.Exporter
import com.autodoomscroller.handsfree.HandsFree
import com.autodoomscroller.handsfree.HandsFreeService
import com.autodoomscroller.service.ReelsAccessibilityService
import com.autodoomscroller.session.SessionController
import com.autodoomscroller.session.SessionMode
import kotlinx.coroutines.launch

@Composable
fun HomeScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var serviceEnabled by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        serviceEnabled = isReelsServiceEnabled(context)
        onPauseOrDispose { }
    }
    val mode by SessionController.mode.collectAsStateWithLifecycle()
    val researchMode by SessionController.researchMode.collectAsStateWithLifecycle()
    val adSkip by SessionController.adSkip.collectAsStateWithLifecycle()
    val handsFreeOn by HandsFree.running.collectAsStateWithLifecycle()
    val realLikes by SessionController.realLikes.collectAsStateWithLifecycle()
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted[Manifest.permission.CAMERA] == true) startHandsFree(context)
    }
    val trainedOn by AppGraph.skipPredictor.trainedOn.collectAsStateWithLifecycle()
    val autoThreshold by AppGraph.skipPredictor.autoThreshold.collectAsStateWithLifecycle()
    val showPredictions by SessionController.showPredictions.collectAsStateWithLifecycle()
    val labeledCounts by AppGraph.reelRepository.observeLabeledCounts()
        .collectAsStateWithLifecycle(initialValue = emptyMap())

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("auto_doomscroller", style = MaterialTheme.typography.headlineMedium)

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Accessibility service", style = MaterialTheme.typography.titleMedium)
                    Text(if (serviceEnabled) "Enabled" else "Not enabled. Turn it on to start.")
                    if (!serviceEnabled) {
                        Button(onClick = {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }) { Text("Open accessibility settings") }
                    }
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Mode", style = MaterialTheme.typography.titleMedium)
                    ModeOption("Off", SessionMode.OFF, mode, enabled = true)
                    ModeOption("Learning: watch normally, it learns", SessionMode.LEARNING, mode, serviceEnabled)
                    // Auto unlocks when the model has shown on its recent days that it is right often enough.
                    ModeOption("Auto: skips what you would skip", SessionMode.AUTO, mode, serviceEnabled && autoThreshold != null)
                    Text(
                        when {
                            trainedOn == null ->
                                "No skip model yet. This phone fits one after a session, once it has seen enough reels."
                            autoThreshold == null ->
                                "Skip model: fitted on this phone from ${trainedOn?.reels} reels up to ${trainedOn?.lastDay}. " +
                                    "Not sure enough yet for Auto mode; it predicts and records its predictions."
                            else ->
                                "Skip model: fitted on this phone from ${trainedOn?.reels} reels up to ${trainedOn?.lastDay}. " +
                                    "Auto mode skips a reel when P(skip) is ${"%.2f".format(autoThreshold)} or more."
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Show predictions")
                            Text(
                                "A small label on each reel with the model's P(skip)",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Switch(checked = showPredictions, onCheckedChange = { SessionController.setShowPredictions(it) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Skip ads")
                            Text(
                                "Swipes past ads as soon as they appear",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Switch(checked = adSkip, onCheckedChange = { SessionController.setAdSkip(it) })
                    }
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Hands-free", style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Control the feed with the front camera")
                            Text(
                                "Shut your eyes for a second, or double wink: next reel · Hold a thumbs-up: like. " +
                                    "Works in Learning and Auto mode.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Switch(
                            checked = handsFreeOn,
                            enabled = serviceEnabled,
                            onCheckedChange = { on ->
                                when {
                                    !on -> context.stopService(Intent(context, HandsFreeService::class.java))
                                    hasCamera(context) -> startHandsFree(context)
                                    else -> cameraPermission.launch(
                                        arrayOf(Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS),
                                    )
                                }
                            },
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Real likes")
                            Text(
                                "Off: likes are kept only in this app and don't change your recommendations",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Switch(checked = realLikes, onCheckedChange = { SessionController.setRealLikes(it) })
                    }
                }
            }

            ReportCard()

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Data", style = MaterialTheme.typography.titleMedium)
                    Text("Labeled: ${labeledCounts.values.sum()}", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Instagram Reels ${labeledCounts[INSTAGRAM] ?: 0} · YouTube Shorts ${labeledCounts[YOUTUBE] ?: 0}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Save thumbnails (research mode)", Modifier.weight(1f))
                        Switch(
                            checked = researchMode,
                            onCheckedChange = { SessionController.setResearchMode(it) },
                        )
                    }
                    Row {
                        Button(onClick = {
                            scope.launch {
                                val dir = Exporter.export(context)
                                Toast.makeText(context, "Exported to ${dir.path}", Toast.LENGTH_LONG).show()
                            }
                        }) { Text("Export") }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = {
                            AppGraph.skipPredictor.forget(AppGraph.appScope)
                            AppGraph.appScope.launch {
                                AppGraph.reelRepository.deleteAll()
                                AppGraph.thumbnailStore.deleteAll()
                            }
                        }) { Text("Delete all data") }
                    }
                }
            }
        }
    }
}

private const val INSTAGRAM = "com.instagram.android"
private const val YOUTUBE = "com.google.android.youtube"

@Composable
private fun ModeOption(label: String, value: SessionMode, current: SessionMode, enabled: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(
            selected = current == value,
            onClick = { SessionController.setMode(value) },
            enabled = enabled,
        )
        Text(label)
    }
}

private fun hasCamera(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

private fun startHandsFree(context: Context) {
    context.startForegroundService(Intent(context, HandsFreeService::class.java))
}

private fun isReelsServiceEnabled(context: Context): Boolean {
    val expected = ComponentName(context, ReelsAccessibilityService::class.java)
    val enabled = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
    ) ?: return false
    return enabled.split(':').any { ComponentName.unflattenFromString(it) == expected }
}
