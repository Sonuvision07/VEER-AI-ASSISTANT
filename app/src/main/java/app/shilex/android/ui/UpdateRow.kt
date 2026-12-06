package app.shilex.android.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shilex.android.BuildConfig
import app.shilex.android.update.UpdateState
import app.shilex.android.update.Updater

/** Whether there is news about an update worth showing above every page. */
fun updateNeedsAttention(state: UpdateState): Boolean = when (state) {
    UpdateState.Idle, UpdateState.Checking, UpdateState.UpToDate -> false
    is UpdateState.Failed -> state.update != null
    else -> true
}

/** Opens Android's install prompt as soon as it asks for one while this app is on screen. */
@Composable
fun ShowInstallPrompt(state: UpdateState) {
    val context = LocalContext.current
    LaunchedEffect(state) {
        if (state is UpdateState.Confirm) runCatching { context.startActivity(state.screen) }
    }
}

/** The state of the in-app update with its one button. */
@Composable
fun UpdateRow() {
    val context = LocalContext.current
    val state by Updater.state.collectAsStateWithLifecycle()
    val detail = when (val s = state) {
        UpdateState.Idle -> "You have build ${BuildConfig.VERSION_CODE}."
        UpdateState.Checking -> "Checking…"
        UpdateState.UpToDate -> "You have the latest build (${BuildConfig.VERSION_CODE})."
        is UpdateState.Available ->
            "Build ${s.update.code} is ready (${s.update.size / 1_000_000} MB). Your data and permissions stay. " +
                "The app may close to install it; open it again afterwards. The first time, Android asks you to " +
                "allow \"Install unknown apps\": allow it, come back and tap Update again."
        is UpdateState.Downloading -> "Downloading build ${s.update.code}: ${s.percent}%"
        UpdateState.Installing -> "Installing…"
        is UpdateState.Confirm -> "Android needs your OK to install it."
        is UpdateState.Failed -> s.message
    }
    var auto by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(Updater.autoOn(context)) }
    SwitchRow(
        "Apne aap update",
        "Nayi build milte hi Wi-Fi pe download ho jati hai. Phir ek notification aata hai: Install dabao. Mobile data pe download nahi hota.",
        auto,
    ) { auto = it; Updater.setAuto(context, it) }
    InfoRow("App update", detail) {
        when (val s = state) {
            UpdateState.Idle, UpdateState.UpToDate -> TextButton(onClick = { Updater.check() }) { Text("Check") }
            is UpdateState.Available -> TextButton(onClick = { Updater.install(context, s.update) }) { Text("Update") }
            is UpdateState.Confirm -> TextButton(onClick = { runCatching { context.startActivity(s.screen) } }) { Text("Install") }
            is UpdateState.Failed -> {
                TextButton(onClick = { s.update?.let { Updater.install(context, it) } ?: Updater.check() }) { Text("Retry") }
                // Plan B: the browser downloads the same file and Android installs it over this app.
                s.update?.let { u ->
                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(u.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
                    ) { Text("Browser") }
                }
            }
            UpdateState.Checking, UpdateState.Installing, is UpdateState.Downloading -> Unit
        }
    }
}
