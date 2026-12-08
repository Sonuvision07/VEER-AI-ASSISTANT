package app.shilex.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Shown instead of the app until the user proves it is them. Shows nothing personal. */
@Composable
fun LockedScreen(onUnlock: () -> Unit) {
    ShilexTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Locked", style = MaterialTheme.typography.headlineSmall)
                Text("Unlock with your fingerprint, face or phone PIN.", modifier = Modifier.padding(top = 8.dp, bottom = 20.dp))
                Button(onClick = onUnlock) { Text("Unlock") }
            }
        }
    }
}
