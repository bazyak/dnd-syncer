package com.bazyak.dndsyncer.wear

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import com.bazyak.dndsyncer.core.Access
import com.bazyak.dndsyncer.core.FileLog
import com.bazyak.dndsyncer.core.LogSettings
import com.bazyak.dndsyncer.core.Shell
import com.bazyak.dndsyncer.core.ShizukuShell
import com.bazyak.dndsyncer.core.Zen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val shizukuListener =
        rikka.shizuku.Shizuku.OnRequestPermissionResultListener { _, _ -> recreate() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { rikka.shizuku.Shizuku.addRequestPermissionResultListener(shizukuListener) }

        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        ShizukuKeepAliveReceiver.schedule(this)

        setContent { MaterialTheme { WelcomeScreen() } }
    }

    override fun onDestroy() {
        runCatching { rikka.shizuku.Shizuku.removeRequestPermissionResultListener(shizukuListener) }
        super.onDestroy()
    }

    companion object {
        const val SHIZUKU_REQUEST = 4242
    }
}

@Composable
private fun WelcomeScreen() {
    val context = LocalContext.current
    var a11y by remember {
        mutableStateOf(Access.isAccessibilityEnabled(context, WatchSyncService::class.java))
    }
    var secure by remember { mutableStateOf(Zen.canWriteSecure(context)) }
    var shell by remember { mutableStateOf(Shell.isAvailable()) }
    var hasToken by remember { mutableStateOf(ShizukuToken.isPresent(context)) }
    var shizukuAsks by remember { mutableStateOf(ShizukuShell.needsPermission()) }
    var starting by remember { mutableStateOf(false) }

    // Токен прилетает с телефона в другом компоненте процесса: без подписки
    // экран показывал бы старое состояние, пока приложение не убьют.
    DisposableEffect(Unit) {
        val unsubscribe = ShizukuToken.observe(context) {
            hasToken = ShizukuToken.isPresent(context)
        }
        onDispose { unsubscribe() }
    }

    val scope = rememberCoroutineScope()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        a11y = Access.isAccessibilityEnabled(context, WatchSyncService::class.java)
        // Права выдали через adb, пока экран был закрыт: включаемся сами,
        // не дожидаясь перезапуска и нажатия кнопки.
        if (!a11y) {
            scope.launch {
                val restored = withContext(Dispatchers.IO) { WatchAccess.restore(context) }
                if (restored) {
                    a11y = Access.isAccessibilityEnabled(context, WatchSyncService::class.java)
                }
            }
        }
        secure = Zen.canWriteSecure(context)
        shell = Shell.isAvailable()
        hasToken = ShizukuToken.isPresent(context)
        shizukuAsks = ShizukuShell.needsPermission()
    }

    val listState = rememberScalingLazyListState()
    ScreenScaffold(scrollState = listState) { contentPadding ->
        ScalingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item { ListHeader { Text(stringResource(R.string.app_name)) } }
            item { Centered(stringResource(R.string.intro), MaterialTheme.typography.bodySmall) }

            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(stringResource(R.string.a11y_title), style = MaterialTheme.typography.titleSmall)
                    Centered(
                        stringResource(if (a11y) R.string.granted else R.string.a11y_missing),
                        MaterialTheme.typography.bodyExtraSmall,
                    )
                    if (!a11y) {
                        Button(
                            onClick = {
                                if (!Access.open(context, Access.accessibilityIntents())) {
                                    Toast.makeText(
                                        context,
                                        R.string.screen_unavailable,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.grant)) }
                    }
                }
            }

            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(stringResource(R.string.shizuku_title), style = MaterialTheme.typography.titleSmall)
                    Centered(
                        stringResource(
                            when {
                                shell -> R.string.granted
                                shizukuAsks -> R.string.shizuku_needs_permission
                                else -> R.string.shizuku_not_running
                            },
                        ),
                        MaterialTheme.typography.bodyExtraSmall,
                    )
                    if (shizukuAsks) {
                        Button(
                            onClick = {
                                ShizukuShell.requestPermission(MainActivity.SHIZUKU_REQUEST)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.grant)) }
                    } else if (!shell) {
                        Button(
                            onClick = {
                                starting = true
                                Toast.makeText(context, R.string.shizuku_starting, Toast.LENGTH_SHORT).show()
                                scope.launch {
                                    // Ждёт отклика Shizuku до ~25 с — только в фоне.
                                    val result = withContext(Dispatchers.IO) {
                                        // applicationContext: подписка на Wi-Fi живёт дольше экрана.
                                        ShizukuStarter.ensureRunning(context.applicationContext).also {
                                            FileLog.d("MainActivity", "Ручной запуск Shizuku: $it")
                                        }
                                    }
                                    Toast.makeText(context, startMessage(result), Toast.LENGTH_LONG).show()
                                    shell = Shell.isAvailable()
                                    shizukuAsks = ShizukuShell.needsPermission()
                                    starting = false
                                }
                            },
                            enabled = !starting,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.shizuku_start)) }
                    }
                }
            }

            item { AdbItem(stringResource(R.string.secure_title), secure) }

            item {
                AdbItem(
                    title = stringResource(R.string.token_title),
                    granted = hasToken,
                    missing = stringResource(R.string.token_missing),
                )
            }

            item {
                var logging by remember { mutableStateOf(LogSettings.isEnabled(context)) }
                SwitchButton(
                    checked = logging,
                    onCheckedChange = {
                        logging = it
                        LogSettings.setEnabled(context, it)
                    },
                    label = { Text(stringResource(R.string.logging)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                )
            }

            item {
                Centered(
                    stringResource(
                        if (a11y && shell && secure) R.string.all_set else R.string.missing_hint,
                    ),
                    MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

/** Чем кончилась попытка запуска — иначе по кнопке не видно ничего. */
private fun startMessage(result: ShizukuStarter.Result): Int = when (result) {
    ShizukuStarter.Result.ALREADY_RUNNING, ShizukuStarter.Result.STARTED -> R.string.shizuku_started
    ShizukuStarter.Result.NO_WIFI -> R.string.shizuku_no_wifi
    ShizukuStarter.Result.NO_TOKEN -> R.string.shizuku_no_token
    ShizukuStarter.Result.FAILED -> R.string.shizuku_failed
}

@Composable
private fun AdbItem(
    title: String,
    granted: Boolean,
    missing: String = stringResource(R.string.adb_only),
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Centered(
            if (granted) stringResource(R.string.present) else missing,
            MaterialTheme.typography.bodyExtraSmall,
        )
    }
}

@Composable
private fun Centered(text: String, style: androidx.compose.ui.text.TextStyle) {
    Text(
        text = text,
        textAlign = TextAlign.Center,
        style = style,
        modifier = Modifier.padding(horizontal = 8.dp),
    )
}
