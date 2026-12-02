package app.shilex.android.store

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** VEER build: no ads, no ad consent request and nothing to buy. */
object Store {
    val state: StateFlow<PassState> = MutableStateFlow(PassState(adFree = true, canBuy = false))

    fun start(context: Context) = Unit

    fun refresh(context: Context) = Unit

    fun buy(activity: Activity): String? = null

    fun updateConsent(activity: Activity) = Unit

    fun privacyOptionsRequired(context: Context): Boolean = false

    fun showPrivacyOptions(activity: Activity) = Unit

    const val ADS = false

    @Composable
    fun AdBanner(quiet: Boolean, modifier: Modifier = Modifier) = Unit
}
