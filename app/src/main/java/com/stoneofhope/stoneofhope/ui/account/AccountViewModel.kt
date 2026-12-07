package com.stoneofhope.stoneofhope.ui.account

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.content.Context
import androidx.annotation.StringRes
import com.stoneofhope.stoneofhope.BuildConfig
import com.stoneofhope.stoneofhope.R
import com.google.firebase.auth.EmailAuthProvider
import com.stoneofhope.stoneofhope.data.account.AccountDeleter
import com.stoneofhope.stoneofhope.data.account.AccountService
import com.stoneofhope.stoneofhope.data.account.DeleteAccountResult
import com.stoneofhope.stoneofhope.data.account.DeviceRegistry
import com.stoneofhope.stoneofhope.data.account.GoogleCredentialSource
import com.stoneofhope.stoneofhope.data.account.SocialSignInException
import com.stoneofhope.stoneofhope.data.account.RegisteredDevice
import com.stoneofhope.stoneofhope.data.crypto.CryptoSession
import com.stoneofhope.stoneofhope.data.remote.firestore.FirebaseBootstrap
import com.stoneofhope.stoneofhope.data.settings.OnboardingPreferences
import com.stoneofhope.stoneofhope.data.subscription.SubscribeFlow
import com.stoneofhope.stoneofhope.data.subscription.SubscribedAccountMemory
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionPurchaseRules
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionStore
import com.stoneofhope.stoneofhope.ui.subscription.findActivity
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionService
import com.stoneofhope.stoneofhope.data.sync.CloudSync
import com.stoneofhope.stoneofhope.data.sync.SyncIdentity
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Instant
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** iOS `AccountSettingsView`: subscribing, the linked devices, deleting the account. */
@HiltViewModel
class AccountViewModel @Inject constructor(
    private val account: AccountService,
    private val google: GoogleCredentialSource,
    private val bootstrap: FirebaseBootstrap,
    private val cloudSync: CloudSync,
    private val identity: SyncIdentity,
    private val devices: DeviceRegistry,
    private val deleter: AccountDeleter,
    private val onboarding: OnboardingPreferences,
    private val clock: Clock,
    private val subscriptionService: SubscriptionService,
    private val subscribeFlow: SubscribeFlow,
    private val subscriptionStore: SubscriptionStore,
    private val subscribedAccount: SubscribedAccountMemory,
    session: CryptoSession,
) : ViewModel() {

    init {
        if (bootstrap.configured.value) account.observe()
    }

    val user = account.user

    private val _paused = MutableStateFlow(account.isSyncPaused)

    /** No cloud session, or a sign-out that did not finish: either way this is a local-only device. An expired subscription does not count. */
    val isAnonymous: StateFlow<Boolean> = combine(user, _paused) { u, paused -> u == null || paused }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val subscription = subscriptionService.entitlement

    private val _devices = MutableStateFlow<List<RegisteredDevice>>(emptyList())
    val deviceList: StateFlow<List<RegisteredDevice>> = _devices.asStateFlow()
    private val _devicesLoading = MutableStateFlow(false)
    val devicesLoading: StateFlow<Boolean> = _devicesLoading.asStateFlow()

    /** Shown in the "Devices" alert. */
    var devicesError by mutableStateOf<String?>(null)
        private set
    var devicePendingRemoval by mutableStateOf<RegisteredDevice?>(null)
    var isRemovingDevice by mutableStateOf(false)
        private set

    /** A subscribe or restore is running. */
    var isWorking by mutableStateOf(false)
        private set

    /** What it ended with, when there is something to tell the user. */
    @get:StringRes var messageRes by mutableStateOf<Int?>(null)

    /** An unexpected failure, shown as is. */
    var errorMessage by mutableStateOf<String?>(null)

    val product = subscriptionStore.product

    val ownsSubscription = subscriptionStore.ownsSubscription

    /** Nobody signed in (or half signed out by an unfinished deletion): subscribing starts with the account chooser. */
    val needsAccount: Boolean get() = identity.sessionUid == null

    fun lastSubscribedAccount() = subscribedAccount.load()

    private var retry: Job? = null

    val now: Instant get() = clock.instant()

    /** An earlier account deletion that did not finish (shown on the signed-out page so it can be resumed). */
    var hasPendingDeletion by mutableStateOf(deleter.hasPendingDeletion)
        private set

    var isDeleting by mutableStateOf(false)
        private set

    /** Message for the delete sheet; a string resource (with an optional argument) so it follows the language. */
    class DeleteMessage(@get:StringRes val res: Int, val arg: String? = null)

    var deleteMessage by mutableStateOf<DeleteMessage?>(null)
        private set

    fun clearDeleteMessage() { deleteMessage = null }

    val canPurchase: Boolean get() = SubscriptionPurchaseRules.canPurchase(subscriptionService.entitlement.value, clock.instant())

    /** Delete with a fresh Google sign-in (the account picker, on top of [activity]). [onDeleted] runs once everything is gone. */
    fun deleteWithGoogle(activity: Context, onDeleted: () -> Unit) = runDeletion(onDeleted) { deleter.deleteAccount(google.credential(activity)) }

    fun deleteWithApple(activity: Context, onDeleted: () -> Unit) =
        runDeletion(onDeleted) { deleter.deleteAccountWithApple(activity.findActivity() ?: error("No activity")) }

    /** Debug builds only: the emulator demo account has no Google sign-in, so it verifies with its email + password. */
    fun deleteWithDemoPassword(onDeleted: () -> Unit) = runDeletion(onDeleted) {
        deleter.deleteAccount(EmailAuthProvider.getCredential(user.value?.email ?: demoEmail, demoPassword))
    }

    private fun runDeletion(onDeleted: () -> Unit, delete: suspend () -> DeleteAccountResult) {
        if (isDeleting) return
        viewModelScope.launch {
            isDeleting = true
            deleteMessage = null
            try {
                val result = try {
                    delete()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SocialSignInException) {
                    if (e.kind == SocialSignInException.Kind.Cancelled) return@launch
                    DeleteAccountResult.ReauthFailed(null)
                }
                deleteMessage = when (result) {
                    DeleteAccountResult.Success -> null
                    DeleteAccountResult.NeedsNetwork -> DeleteMessage(R.string.account_delete_needs_network)
                    DeleteAccountResult.WrongAccount -> DeleteMessage(R.string.account_delete_wrong_account)
                    is DeleteAccountResult.ReauthFailed -> result.message?.let { DeleteMessage(R.string.account_delete_failed, it) } ?: DeleteMessage(R.string.account_auth_no_user)
                    DeleteAccountResult.Incomplete -> DeleteMessage(R.string.account_delete_incomplete)
                    DeleteAccountResult.RequiresReauth -> DeleteMessage(R.string.account_delete_requires_reauth)
                    is DeleteAccountResult.DeleteFailed -> DeleteMessage(R.string.account_delete_failed, result.message.orEmpty())
                }
                refreshState()
                if (result == DeleteAccountResult.Success) onDeleted()
            } finally {
                isDeleting = false
            }
        }
    }

    // Developer section (debug builds only).
    val unlockedUid = session.unlockedUid
    val isSyncing = cloudSync.isSyncing
    var syncMessage by mutableStateOf<String?>(null)
        private set
    val firebaseMode: String
        get() = when {
            !bootstrap.configured.value -> "Firebase not started"
            bootstrap.emulator != null -> "Firebase emulator · ${bootstrap.emulator.host} · ${bootstrap.emulator.projectId}"
            else -> "Firebase production"
        }
    val demoEmail: String = BuildConfig.DEMO_AUTH_EMAIL
    val demoPassword: String = BuildConfig.DEMO_AUTH_PASSWORD

    init {
        // Reload the linked devices whenever the subscriber changes (listing writes this device's row, so subscribers only).
        viewModelScope.launch {
            combine(user.map { it?.uid }, _paused, subscriptionService.entitlement) { uid, paused, entitlement ->
                uid.takeIf { !paused && entitlement.subscription?.status == SubscriptionState.Status.Active }
            }
                .distinctUntilChanged()
                .collect { uid -> if (uid == null) _devices.value = emptyList() else loadDevices(uid) }
        }
    }

    /** Starts Firebase (iOS `configureIfNeeded`). */
    fun prepareCloud() {
        onboarding.optIntoCloud()
        if (bootstrap.configureIfNeeded()) account.observe()
    }

    /** The page came up: the product (price, trial) and the latest subscription. */
    fun refresh() {
        viewModelScope.launch { subscriptionStore.load() }
        val uid = identity.sessionUid ?: return
        viewModelScope.launch { subscriptionService.refreshFromServer(uid) }
    }

    /** Debug "Developer demo (email)": a missing emulator account is created on the spot. */
    fun signInWithEmail(email: String, password: String) = runWork {
        prepareCloud()
        check(bootstrap.configured.value) { "Cloud sync isn't available in this build" }
        account.signInWithEmail(email.trim(), password, createIfMissing = bootstrap.emulator != null)
        identity.sessionUid?.let { subscriptionService.refreshFromServer(it) }
    }

    /** Signed in already: straight to the payment sheet (or the restore). */
    fun subscribe(activity: Context, kind: SubscribeFlow.Kind) = runFlow(activity, kind, signIn = null)

    fun subscribeWithGoogle(activity: Context, kind: SubscribeFlow.Kind) =
        runFlow(activity, kind) { account.linkOrSignIn(google.credential(activity)) }

    fun subscribeWithApple(activity: Context, kind: SubscribeFlow.Kind) =
        runFlow(activity, kind) { account.signInWithApple(activity.findActivity() ?: error("No activity")) }

    private fun runFlow(activity: Context, kind: SubscribeFlow.Kind, signIn: (suspend () -> Unit)?) = runWork {
        check(bootstrap.configured.value) { "Cloud sync isn't available in this build" }
        val host = activity.findActivity() ?: error("No activity")
        val outcome = subscribeFlow.run(host, kind, signIn)
        messageRes = AccountMessages.res(outcome)
        if (outcome == SubscribeFlow.Outcome.Pending || outcome == SubscribeFlow.Outcome.Activating) keepChecking()
    }

    /** The listener updates the page by itself; this covers a listener that is not delivering. */
    private fun keepChecking() {
        retry?.cancel()
        retry = viewModelScope.launch {
            repeat(12) {
                delay(10_000)
                val uid = identity.sessionUid ?: return@launch
                if (subscriptionService.entitlement.value.subscription?.status == SubscriptionState.Status.Active) return@launch
                subscriptionService.refreshFromServer(uid)
            }
        }
    }

    fun reloadDevices() {
        val uid = user.value?.uid ?: return
        val active = subscriptionService.entitlement.value.subscription?.status == SubscriptionState.Status.Active
        if (!_paused.value && active) viewModelScope.launch { loadDevices(uid) }
    }

    private suspend fun loadDevices(uid: String) {
        _devicesLoading.value = true
        try {
            _devices.value = devices.list(uid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            devicesError = e.message ?: e.javaClass.simpleName
        } finally {
            _devicesLoading.value = false
        }
    }

    fun confirmRemoveDevice() {
        val device = devicePendingRemoval ?: return
        val uid = user.value?.uid ?: return
        viewModelScope.launch {
            isRemovingDevice = true
            try {
                devices.remove(uid, device)
                _devices.value = devices.list(uid)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                devicesError = e.message ?: e.javaClass.simpleName
            } finally {
                isRemovingDevice = false
                devicePendingRemoval = null
            }
        }
    }

    fun dismissDevicesError() { devicesError = null }

    fun syncNow() {
        viewModelScope.launch {
            syncMessage = try {
                cloudSync.fullSync(identity.currentAuthUid ?: error("Not signed in"))
                "Sync finished"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.message ?: e.javaClass.simpleName
            }
        }
    }

    private fun refreshState() {
        hasPendingDeletion = deleter.hasPendingDeletion
        _paused.value = account.isSyncPaused
        _devices.value = if (user.value == null || _paused.value) emptyList() else _devices.value
    }

    private fun runWork(block: suspend () -> Unit) {
        if (isWorking) return
        viewModelScope.launch {
            isWorking = true
            messageRes = null
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMessage = e.message ?: e.javaClass.simpleName
            } finally {
                isWorking = false
                refreshState()
                // Listing devices writes this device's row, so only for a subscriber.
                reloadDevices()
            }
        }
    }
}

/** What each end of the subscribe flow says (null = nothing). */
object AccountMessages {
    @StringRes
    fun res(outcome: SubscribeFlow.Outcome): Int? = when (outcome) {
        SubscribeFlow.Outcome.Subscribed, SubscribeFlow.Outcome.SignInCancelled -> null
        SubscribeFlow.Outcome.SignInFailed -> R.string.subscribe_message_sign_in_failed
        SubscribeFlow.Outcome.NotCompleted -> R.string.subscribe_message_not_completed
        SubscribeFlow.Outcome.Unavailable -> R.string.subscribe_message_unavailable
        SubscribeFlow.Outcome.Offline -> R.string.subscribe_message_offline
        SubscribeFlow.Outcome.NotAllowed -> R.string.subscribe_message_not_allowed
        SubscribeFlow.Outcome.NotForSale -> R.string.subscribe_message_not_for_sale
        SubscribeFlow.Outcome.Pending -> R.string.subscribe_message_pending
        SubscribeFlow.Outcome.Activating -> R.string.subscribe_message_activating
        SubscribeFlow.Outcome.NothingToRestore -> R.string.subscribe_message_nothing_to_restore
        SubscribeFlow.Outcome.OtherAccount -> R.string.subscribe_message_other_account
    }
}
