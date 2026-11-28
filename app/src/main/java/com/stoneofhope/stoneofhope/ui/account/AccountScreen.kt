package com.stoneofhope.stoneofhope.ui.account

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stoneofhope.stoneofhope.BuildConfig
import com.stoneofhope.stoneofhope.R
import com.stoneofhope.stoneofhope.data.account.RegisteredDevice
import com.stoneofhope.stoneofhope.data.subscription.SubscribeFlow
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionEntitlement
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionPurchaseRules
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionState
import com.stoneofhope.stoneofhope.ui.subscription.ChooseAccountSheet
import com.stoneofhope.stoneofhope.ui.subscription.SubscribeButton
import com.stoneofhope.stoneofhope.ui.subscription.manageSubscriptionUrl
import com.stoneofhope.stoneofhope.ui.subscription.openUrl
import com.stoneofhope.stoneofhope.ui.subscription.subscriptionColors
import java.text.DateFormat
import java.time.Instant
import java.util.Date

/**
 * The Account page (iOS `AccountSettingsView`). Without an active subscription: the free app, the subscription
 * and "Subscribe". Subscribed: the subscription, linked devices, "End subscription" and (small, at the bottom)
 * delete account. There is no sign-out button; only a subscribe attempt that fails signs out by itself.
 */
@Composable
fun AccountScreen(
    onBack: () -> Unit,
    onAccountDeleted: () -> Unit,
    viewModel: AccountViewModel = hiltViewModel(),
) {
    val user by viewModel.user.collectAsStateWithLifecycle()
    val isAnonymous by viewModel.isAnonymous.collectAsStateWithLifecycle()
    val entitlement by viewModel.subscription.collectAsStateWithLifecycle()
    val product by viewModel.product.collectAsStateWithLifecycle()
    val ownsSubscription by viewModel.ownsSubscription.collectAsStateWithLifecycle()
    var chooser by rememberSaveable { mutableStateOf<SubscribeFlow.Kind?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var showDeleteSheet by rememberSaveable { mutableStateOf(false) }
    var showOtherStore by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val colors = subscriptionColors

    LaunchedEffect(Unit) { viewModel.refresh() }

    val signedIn = user.takeUnless { isAnonymous }
    val active = signedIn != null && !viewModel.isWorking && entitlement.subscription?.status == SubscriptionState.Status.Active
    // Google and Apple with the same email are one account, so the sign-in method is not shown.
    val accountDisplay = signedIn?.let { it.emails.firstOrNull() ?: stringResource(R.string.account_email_none) }
    val otherStore = when (val other = SubscriptionPurchaseRules.otherStore(entitlement)) {
        null -> null
        SubscriptionPurchaseRules.OtherStore.AppStore -> stringResource(R.string.subscribe_store_app_store)
        is SubscriptionPurchaseRules.OtherStore.Unknown -> other.raw
    }
    fun start(kind: SubscribeFlow.Kind) {
        viewModel.prepareCloud()
        // Signed out (or half signed out by an unfinished deletion): choose an account first.
        if (viewModel.needsAccount) chooser = kind else viewModel.subscribe(context, kind)
    }
    // The store's own page; an app cannot cancel a subscription itself.
    val manage = {
        if (otherStore != null) showOtherStore = true else openUrl(context, manageSubscriptionUrl(context.packageName))
    }

    Box(Modifier.fillMaxSize().background(colors.page)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().testTag("accountScreen")) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back), tint = colors.accent) }
                Text(
                    stringResource(R.string.account_title), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = colors.text,
                    modifier = Modifier.semantics { heading() },
                )
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val pageHeight = maxHeight
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    // At least a page tall, so the links and account actions sit at the bottom.
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = pageHeight).padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            if (active) {
                                SubscribedSummaryCard(
                                    entitlement = entitlement,
                                    price = product?.displayPrice,
                                    accountDisplay = accountDisplay,
                                    otherStore = otherStore,
                                    showsSubscribe = viewModel.canPurchase,
                                    onSubscribe = { start(SubscribeFlow.Kind.Purchase) },
                                    onManage = manage,
                                )
                                LinkedDevices(viewModel)
                            } else {
                                // An account deletion that didn't finish: let the user retry it.
                                if (isAnonymous && viewModel.hasPendingDeletion) {
                                    Card {
                                        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                                            TextButton(onClick = { showDeleteSheet = true }, modifier = Modifier.testTag("resumeDelete")) {
                                                Text(stringResource(R.string.account_delete_resume), color = colors.danger)
                                            }
                                            Text(stringResource(R.string.account_delete_resume_footer), style = MaterialTheme.typography.bodySmall, color = colors.secondary)
                                        }
                                    }
                                }
                                UnsubscribedCards(
                                    accountDisplay = accountDisplay,
                                    statusNote = if (signedIn != null && entitlement.subscription?.phase == SubscriptionState.Phase.ExpiredPurged) {
                                        stringResource(R.string.subscription_banner_purged)
                                    } else null,
                                    price = product?.displayPrice,
                                    trialDays = product?.trialDays,
                                    isRenewal = signedIn != null && entitlement.subscription?.status == SubscriptionState.Status.Expired,
                                    // Signed in: nothing to sell until the subscription has been read.
                                    canSubscribe = !viewModel.isWorking && (signedIn == null || viewModel.canPurchase),
                                    onSubscribe = { start(SubscribeFlow.Kind.Purchase) },
                                )
                            }
                        }
                        Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            if (active) {
                                // Already cancelled: nothing left to end.
                                if (entitlement.subscription?.willRenew == true) Card {
                                    TextButton(onClick = manage, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("endSubscription")) {
                                        Text(stringResource(R.string.subscription_end), color = colors.danger, fontSize = 16.sp)
                                    }
                                }
                                Text(stringResource(R.string.subscription_end_footer), fontSize = 12.sp, lineHeight = 18.sp, color = colors.secondary, textAlign = TextAlign.Center)
                            } else {
                                // Nothing to restore for someone who never subscribed: neither this account, nor this
                                // device, nor this Google account has had a subscription.
                                val showsRestore = (signedIn != null && entitlement.subscription != null) ||
                                    viewModel.lastSubscribedAccount() != null || ownsSubscription
                                UnsubscribedFooter(showsRestore, canRestore = !viewModel.isWorking) { start(SubscribeFlow.Kind.Restore) }
                            }
                            // Also without a subscription: the account stays after one ends, so it must stay deletable.
                            if (signedIn != null && !viewModel.isWorking) {
                                TextButton(onClick = { confirmDelete = true }, modifier = Modifier.testTag("deleteAccount")) {
                                    Text(stringResource(R.string.account_delete), fontSize = 13.sp, color = colors.secondary, textDecoration = TextDecoration.Underline)
                                }
                            }
                        }
                    }
                    if (BuildConfig.DEBUG) DeveloperSection(viewModel, signedIn = signedIn != null)
                }
            }
        }
        if (viewModel.isWorking) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.15f)).pointerInput(Unit) {}, contentAlignment = Alignment.Center) {
                Surface(shape = RoundedCornerShape(12.dp), color = colors.card) {
                    Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = colors.accent)
                        Text(stringResource(R.string.subscribe_working), color = colors.text)
                    }
                }
            }
        }
    }

    chooser?.let { kind ->
        ChooseAccountSheet(
            kind = kind,
            trialDays = product?.trialDays,
            lastAccount = viewModel.lastSubscribedAccount(),
            onApple = { chooser = null; viewModel.subscribeWithApple(context, kind) },
            onGoogle = { chooser = null; viewModel.subscribeWithGoogle(context, kind) },
            onCancel = { chooser = null },
        )
    }

    viewModel.messageRes?.let { res ->
        MessageDialog(stringResource(R.string.account_subscription), stringResource(res), "subscribeResultOk") { viewModel.messageRes = null }
    }
    viewModel.errorMessage?.let { message ->
        MessageDialog(stringResource(R.string.account_subscription), message, "accountErrorOk") { viewModel.errorMessage = null }
    }
    if (showOtherStore) {
        MessageDialog(stringResource(R.string.account_subscription), stringResource(R.string.subscribe_other_store, otherStore.orEmpty()), "otherStoreOk") { showOtherStore = false }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.account_delete_confirm_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.account_delete_confirm_message))
                    Text(stringResource(R.string.account_delete_store_note), fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { openUrl(context, manageSubscriptionUrl(context.packageName)) }, modifier = Modifier.testTag("deleteManageSubscription")) {
                        Text(stringResource(R.string.account_delete_manage_subscription))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; showDeleteSheet = true }, modifier = Modifier.testTag("confirmDeleteContinue")) {
                    Text(stringResource(R.string.account_delete_confirm_action), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (showDeleteSheet) DeleteAccountSheet(viewModel, onDismiss = { showDeleteSheet = false }, onDeleted = { showDeleteSheet = false; onAccountDeleted() })
}

@Composable
private fun MessageDialog(title: String, text: String, tag: String, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onClose, modifier = Modifier.testTag(tag)) { Text(stringResource(R.string.ok)) } },
    )
}

/** Status, when it renews or ends, the account, manage (iOS `SubscribedSummaryCard`). */
@Composable
private fun SubscribedSummaryCard(
    entitlement: SubscriptionEntitlement,
    price: String?,
    accountDisplay: String?,
    otherStore: String?,
    showsSubscribe: Boolean,
    onSubscribe: () -> Unit,
    onManage: () -> Unit,
) {
    val colors = subscriptionColors
    // Cancelled: still running, but it ends and does not renew.
    val expiring = entitlement.subscription?.willRenew == false
    @Composable
    fun line(text: String, tag: String? = null) {
        Text(text, fontSize = 14.sp, lineHeight = 22.sp, color = colors.text, modifier = if (tag != null) Modifier.testTag(tag) else Modifier)
    }
    Card(fill = colors.tint) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(if (expiring) R.string.subscribed_status_expiring else R.string.subscribed_status_title), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.accent,
                modifier = Modifier.semantics { heading() }.testTag("accountSubscription"),
            )
            when (val detail = AccountPresentation.detail(entitlement)) {
                AccountPresentation.Detail.None -> Unit
                is AccountPresentation.Detail.Renews -> line(
                    if (detail.priceShown && price != null) stringResource(R.string.subscribed_renews_price, formatDate(detail.on), price)
                    else stringResource(R.string.subscribed_renews, formatDate(detail.on)),
                    "subscriptionDetail",
                )
                is AccountPresentation.Detail.Ends -> line(stringResource(R.string.subscribed_ends, formatDate(detail.on)), "subscriptionDetail")
            }
            if (AccountPresentation.billingIssue(entitlement)) {
                Text(stringResource(R.string.account_subscription_billing_issue), style = MaterialTheme.typography.bodySmall, color = colors.danger)
            }
            if (accountDisplay != null) {
                SelectionContainer {
                    Text(
                        stringResource(R.string.subscribed_email, accountDisplay), fontSize = 16.sp, fontWeight = FontWeight.Bold,
                        color = colors.accent, modifier = Modifier.padding(top = 6.dp).testTag("accountEmail"),
                    )
                }
                Text(stringResource(R.string.login_email_hint), style = MaterialTheme.typography.bodySmall, color = colors.secondary)
                Text(stringResource(R.string.login_email_store_hint), style = MaterialTheme.typography.bodySmall, color = colors.secondary)
            }
            if (otherStore != null) line(stringResource(R.string.subscribe_other_store, otherStore))
            // A subscription that is about to end without renewing can be bought again.
            if (showsSubscribe) SubscribeButton(stringResource(if (expiring) R.string.subscribe_renew else R.string.subscribe_action), true, onSubscribe, "accountSubscribe")
            TextButton(onClick = onManage, contentPadding = PaddingValues(0.dp), modifier = Modifier.testTag("accountManageSubscription")) {
                Text(stringResource(R.string.subscribe_manage), color = colors.accent, fontSize = 16.sp)
            }
        }
    }
}

/** iOS `DeleteAccountSheet`: lead with what is about to be deleted, then verify with a fresh sign-in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeleteAccountSheet(viewModel: AccountViewModel, onDismiss: () -> Unit, onDeleted: () -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = { if (!viewModel.isDeleting) { viewModel.clearDeleteMessage(); onDismiss() } }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).testTag("deleteSheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Outlined.Warning, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(36.dp))
            Text(stringResource(R.string.account_delete_warning_title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Text(stringResource(R.string.account_delete_warning_body), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Text(stringResource(R.string.account_delete_store_note), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            TextButton(onClick = { openUrl(context, manageSubscriptionUrl(context.packageName)) }) { Text(stringResource(R.string.account_delete_manage_subscription)) }
            HorizontalDivider()
            Text(stringResource(R.string.account_delete_reauth_header), style = MaterialTheme.typography.titleSmall)
            // Only the sign-in the account uses; both when that can't be told (a retry after the session ended).
            val providers = viewModel.user.value?.providerIds.orEmpty()
            val unknown = providers.none { it == "google.com" || it == "apple.com" }
            if (unknown || "apple.com" in providers) OutlinedButton(
                onClick = { viewModel.deleteWithApple(context, onDeleted) },
                enabled = !viewModel.isDeleting,
                modifier = Modifier.fillMaxWidth().testTag("deleteWithApple"),
            ) { Text(stringResource(R.string.account_delete_with_apple), color = MaterialTheme.colorScheme.error) }
            if (unknown || "google.com" in providers) OutlinedButton(
                onClick = { viewModel.deleteWithGoogle(context, onDeleted) },
                enabled = !viewModel.isDeleting,
                modifier = Modifier.fillMaxWidth().testTag("deleteWithGoogle"),
            ) { Text(stringResource(R.string.account_delete_with_google), color = MaterialTheme.colorScheme.error) }
            if (BuildConfig.DEBUG) {
                OutlinedButton(
                    onClick = { viewModel.deleteWithDemoPassword(onDeleted) },
                    enabled = !viewModel.isDeleting,
                    modifier = Modifier.fillMaxWidth().testTag("deleteWithDemo"),
                ) { Text("Developer demo: verify with email password & delete", color = MaterialTheme.colorScheme.error) }
            }
            Text(stringResource(R.string.account_delete_reauth_footer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            if (viewModel.isDeleting) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.account_delete_in_progress), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            viewModel.deleteMessage?.let { message ->
                Text(
                    message.arg?.let { stringResource(message.res, it) } ?: stringResource(message.res),
                    color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("deleteError"), textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private fun formatDate(at: Instant): String = DateFormat.getDateInstance(DateFormat.LONG).format(Date.from(at))

@Composable
private fun LinkedDevices(viewModel: AccountViewModel) {
    val devices by viewModel.deviceList.collectAsStateWithLifecycle()
    val loading by viewModel.devicesLoading.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(R.string.account_devices_section),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp),
        )
        Card {
            Column(Modifier.testTag("linkedDevices")) {
                when {
                    loading && devices.isEmpty() -> Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.account_devices_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    devices.isEmpty() -> Text(stringResource(R.string.account_devices_empty), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> devices.forEachIndexed { index, device ->
                        DeviceRow(device, viewModel)
                        if (index < devices.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    }
                }
            }
        }
    }

    viewModel.devicePendingRemoval?.let { device ->
        val label = deviceTitle(device).let { if (device.isCurrentDevice || device.isWeb) it else "$it · ${stringResource(R.string.account_device_id_suffix, device.idSuffix)}" }
        AlertDialog(
            onDismissRequest = { viewModel.devicePendingRemoval = null },
            title = { Text(stringResource(R.string.account_devices_remove_title)) },
            text = { Text(stringResource(R.string.account_devices_remove_message, label)) },
            confirmButton = {
                TextButton(onClick = viewModel::confirmRemoveDevice, enabled = !viewModel.isRemovingDevice, modifier = Modifier.testTag("confirmRemoveDevice")) {
                    Text(stringResource(R.string.account_devices_remove), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { viewModel.devicePendingRemoval = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    viewModel.devicesError?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::dismissDevicesError,
            title = { Text(stringResource(R.string.account_devices_error_title)) },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = viewModel::dismissDevicesError) { Text(stringResource(R.string.ok)) } },
        )
    }
}

@Composable
private fun deviceTitle(device: RegisteredDevice): String = when {
    device.isWeb -> stringResource(R.string.account_device_web)
    device.isCurrentDevice -> stringResource(R.string.account_device_this)
    else -> device.modelIdentifier
}

@Composable
private fun DeviceRow(device: RegisteredDevice, viewModel: AccountViewModel) {
    val colors = subscriptionColors
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 8.dp).testTag("device_${device.deviceId}"), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(deviceTitle(device), fontSize = 16.sp, color = colors.text)
            // Tells two phones of the same model apart when removing one.
            if (device.canRemove) {
                Text(
                    stringResource(R.string.account_device_id_suffix, device.idSuffix),
                    style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = colors.secondary,
                )
            }
            Text(
                device.lastUpdatedAt?.let { stringResource(R.string.account_device_last_upload, formatTimestamp(it)) }
                    ?: stringResource(R.string.account_device_last_upload_never),
                fontSize = 13.sp, color = colors.secondary,
            )
            if (device.canRemove && device.isPossiblyInactive(viewModel.now)) {
                Text(stringResource(R.string.account_device_inactive), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
            }
        }
        if (device.canRemove) {
            TextButton(onClick = { viewModel.devicePendingRemoval = device }, enabled = !viewModel.isRemovingDevice) {
                Text(stringResource(R.string.account_devices_remove), color = colors.danger)
            }
        }
    }
}

private fun formatTimestamp(at: Instant): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date.from(at))

/** Debug builds only: which Firebase this build talks to, the note key, and a manual sync. */
@Composable
private fun DeveloperSection(viewModel: AccountViewModel, signedIn: Boolean) {
    val user by viewModel.user.collectAsStateWithLifecycle()
    val unlockedUid by viewModel.unlockedUid.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Developer (debug build)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp))
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(viewModel.firebaseMode, style = MaterialTheme.typography.bodyMedium)
                user?.let {
                    Text("uid: ${it.uid}", style = MaterialTheme.typography.bodySmall)
                    Text(if (unlockedUid == it.uid) "Note key: unlocked" else "Note key: locked", style = MaterialTheme.typography.bodySmall)
                }
                if (!signedIn) {
                    var email by rememberSaveable { mutableStateOf(viewModel.demoEmail) }
                    var password by rememberSaveable { mutableStateOf(viewModel.demoPassword) }
                    OutlinedTextField(
                        value = email, onValueChange = { email = it }, label = { Text(stringResource(R.string.account_email)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth().testTag("demoEmail"),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    )
                    OutlinedTextField(
                        value = password, onValueChange = { password = it }, label = { Text("Password") },
                        singleLine = true, modifier = Modifier.fillMaxWidth().testTag("demoPassword"),
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                    Button(
                        onClick = { viewModel.signInWithEmail(email, password) },
                        enabled = !viewModel.isWorking && email.isNotBlank() && password.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().testTag("demoSignIn"),
                    ) { Text("Developer demo (email)") }
                }
                if (signedIn) {
                    OutlinedButton(onClick = viewModel::syncNow, enabled = !isSyncing, modifier = Modifier.testTag("syncButton")) { Text("Sync now") }
                }
                viewModel.syncMessage?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
internal fun Card(fill: Color = subscriptionColors.card, content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = fill, modifier = Modifier.fillMaxWidth()) { content() }
}
