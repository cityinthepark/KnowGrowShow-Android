package com.stoneofhope.stoneofhope.ui.subscription

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.stoneofhope.stoneofhope.R
import com.stoneofhope.stoneofhope.data.subscription.SUBSCRIPTION_PRODUCT_ID
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionPurchaseRules
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionService
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionState
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionStore
import com.stoneofhope.stoneofhope.data.sync.SyncIdentity
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

/** Google Play's "manage this subscription" page (iOS opens the App Store's). */
fun manageSubscriptionUrl(packageName: String) =
    "https://play.google.com/store/account/subscriptions?sku=$SUBSCRIPTION_PRODUCT_ID&package=$packageName"

/** Which footer note the purchase page shows under the benefits (iOS `SubscribeView` footer). */
sealed interface SubscribeNote {
    data object None : SubscribeNote
    data object OtherStoreAppStore : SubscribeNote
    data class OtherStoreUnknown(val name: String) : SubscribeNote
    data object Pending : SubscribeNote
    data object Unavailable : SubscribeNote
}

@HiltViewModel
class SubscribeViewModel @Inject constructor(
    private val store: SubscriptionStore,
    private val service: SubscriptionService,
    private val identity: SyncIdentity,
    private val clock: Clock,
) : ViewModel() {
    val product = store.product
    val isLoading = store.isLoading
    val isWorking = store.isWorking
    val notice = store.notice
    val entitlement = service.entitlement

    private val _done = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emits once the subscription is active, so the page can close. */
    val done: SharedFlow<Unit> = _done.asSharedFlow()

    val canPurchase get() = SubscriptionPurchaseRules.canPurchase(service.entitlement.value, clock.instant())

    fun note(): SubscribeNote {
        when (val other = SubscriptionPurchaseRules.otherStore(entitlement.value)) {
            SubscriptionPurchaseRules.OtherStore.AppStore -> return SubscribeNote.OtherStoreAppStore
            is SubscriptionPurchaseRules.OtherStore.Unknown -> return SubscribeNote.OtherStoreUnknown(other.raw)
            null -> Unit
        }
        return when (notice.value) {
            SubscriptionStore.Notice.Pending -> SubscribeNote.Pending
            SubscriptionStore.Notice.Unavailable -> SubscribeNote.Unavailable
            null -> SubscribeNote.None
        }
    }

    fun load() {
        store.clearNotice()
        viewModelScope.launch { store.load() }
    }

    fun purchase(activity: Activity) {
        val uid = identity.sessionUid ?: return
        viewModelScope.launch { if (store.purchase(activity, uid)) _done.emit(Unit) }
    }

    fun restore() {
        val uid = identity.sessionUid ?: return
        viewModelScope.launch {
            store.restore(uid)
            if (service.entitlement.value.subscription?.status == SubscriptionState.Status.Active) _done.emit(Unit)
        }
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** iOS `SubscribeView`: shown after signing in without an active subscription and from the Account page. Closing it means "not now". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscribeScreen(onClose: () -> Unit, viewModel: SubscribeViewModel = hiltViewModel()) {
    val product by viewModel.product.collectAsStateWithLifecycle()
    val loading by viewModel.isLoading.collectAsStateWithLifecycle()
    val working by viewModel.isWorking.collectAsStateWithLifecycle()
    val entitlement by viewModel.entitlement.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(Unit) { viewModel.load() }
    LaunchedEffect(Unit) { viewModel.done.collect { onClose() } }

    Column(Modifier.fillMaxSize().safeDrawingPadding().testTag("subscribeScreen")) {
        TopAppBar(
            title = { Text(stringResource(R.string.account_subscription)) },
            navigationIcon = {
                IconButton(onClick = onClose, modifier = Modifier.testTag("subscribeNotNow")) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.subscribe_not_now))
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            windowInsets = WindowInsets(0),
        )
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.subscribe_benefits), style = MaterialTheme.typography.bodyLarge)
                    val p = product
                    if (p != null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(p.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            Text(stringResource(R.string.subscribe_monthly, p.displayPrice), Modifier.testTag("subscribePrice"))
                        }
                        p.trialDays?.let { Text(stringResource(R.string.subscribe_trial_days, it), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    } else if (loading) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }
            }
            // Re-read on every change of what it depends on.
            val note = remember(entitlement, notice) { viewModel.note() }
            noteText(note)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp).testTag("subscribeNote"))
            }

            if (viewModel.canPurchase) {
                Button(
                    onClick = { context.findActivity()?.let(viewModel::purchase) },
                    enabled = product != null && !working,
                    modifier = Modifier.fillMaxWidth().testTag("subscribeButton"),
                ) {
                    Text(stringResource(R.string.subscribe_action))
                    if (working) CircularProgressIndicator(Modifier.padding(start = 12.dp).size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                }
                OutlinedButton(onClick = viewModel::restore, enabled = !working, modifier = Modifier.fillMaxWidth().testTag("subscribeRestore")) {
                    Text(stringResource(R.string.subscribe_restore))
                }
                Text(
                    stringResource(R.string.subscribe_terms),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            Column {
                TextButton(onClick = { openUrl(context, manageSubscriptionUrl(context.packageName)) }, modifier = Modifier.fillMaxWidth().testTag("subscribeManage")) {
                    Text(stringResource(R.string.subscribe_manage))
                }
                TextButton(onClick = { openUrl(context, PRIVACY_URL) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.privacy_policy)) }
                TextButton(onClick = { openUrl(context, TERMS_URL) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.terms_of_use)) }
            }
        }
    }
}

@Composable
private fun noteText(note: SubscribeNote): String? = when (note) {
    SubscribeNote.None -> null
    SubscribeNote.OtherStoreAppStore -> stringResource(R.string.subscribe_other_store, stringResource(R.string.subscribe_store_app_store))
    is SubscribeNote.OtherStoreUnknown -> stringResource(R.string.subscribe_other_store, note.name)
    SubscribeNote.Pending -> stringResource(R.string.subscribe_pending)
    SubscribeNote.Unavailable -> stringResource(R.string.subscribe_unavailable)
}

internal const val PRIVACY_URL = "https://stoneofhope.app/privacy.html"
internal const val TERMS_URL = "https://stoneofhope.app/terms.html"

internal fun openUrl(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@HiltViewModel
class SubscribePromptViewModel @Inject constructor(private val service: SubscriptionService, private val clock: Clock) : ViewModel() {
    val promptRequested = service.promptRequested
    val entitlement = service.entitlement

    /** Called once the subscription is known: true when the purchase page should open (iOS `SubscribePromptModifier.evaluate`). */
    fun takePrompt(): Boolean {
        if (!service.promptRequested.value || service.entitlement.value == com.stoneofhope.stoneofhope.data.subscription.SubscriptionEntitlement.Unknown) return false
        service.consumePurchasePrompt()
        return SubscriptionPurchaseRules.canPurchase(service.entitlement.value, clock.instant())
    }
}

/** Offers the purchase page once, right after a sign-in that left the account without an active subscription. */
@Composable
fun SubscribePromptEffect(onOpen: () -> Unit, viewModel: SubscribePromptViewModel = hiltViewModel()) {
    val requested by viewModel.promptRequested.collectAsStateWithLifecycle()
    val entitlement by viewModel.entitlement.collectAsStateWithLifecycle()
    // Consuming the flag changes `requested`, which would cancel an effect keyed on it mid-delay: open from a scope that outlives it.
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val open by androidx.compose.runtime.rememberUpdatedState(onOpen)
    LaunchedEffect(requested, entitlement) {
        if (viewModel.takePrompt()) {
            scope.launch {
                kotlinx.coroutines.delay(700) // the sign-in sheet may still be closing
                open()
            }
        }
    }
}
