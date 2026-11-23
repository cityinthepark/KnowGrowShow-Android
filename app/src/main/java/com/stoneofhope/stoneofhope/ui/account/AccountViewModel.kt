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

/** iOS `AccountSettingsView` + `AccountRegistrationSheet`: who is signed in, the linked devices, subscription, signing out of this device. */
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

    var isSigningOut by mutableStateOf(false)
        private set

    /** Busy while a registration / sign-in runs, with the message for the "Could not register" alert. */
    var isRegistering by mutableStateOf(false)
        private set
    var registerError by mutableStateOf<String?>(null)

    /** What the subscribe button ended with, when it is worth telling the user (null = nothing to say). */
    @get:StringRes var subscribeResultRes by mutableStateOf<Int?>(null)

    /** The product shown on the registration sheet (price and free-trial length). */
    val subscribeProduct = subscriptionStore.product

    /** Same alert, for failures that have a localized message (Google sign-in). */
    @get:StringRes var registerErrorRes by mutableStateOf<Int?>(null)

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
    fun deleteWithGoogle(activity: Context, onDeleted: () -> Unit) = runDeletion(onDeleted) { google.credential(activity) }

    /** Debug builds only: the emulator demo account has no Google sign-in, so it verifies with its email + password. */
    fun deleteWithDemoPassword(onDeleted: () -> Unit) = runDeletion(onDeleted) {
        EmailAuthProvider.getCredential(user.value?.email ?: demoEmail, demoPassword)
    }

    private fun runDeletion(onDeleted: () -> Unit, credential: suspend () -> com.google.firebase.auth.AuthCredential) {
        if (isDeleting) return
        viewModelScope.launch {
            isDeleting = true
            deleteMessage = null
            try {
                val result = try {
                    deleter.deleteAccount(credential())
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
        // Reload the linked devices whenever the signed-in account (or the paused state) changes.
        viewModelScope.launch {
            combine(user.map { it?.uid }, _paused) { uid, paused -> uid.takeIf { !paused } }
                .distinctUntilChanged()
                .collect { uid -> if (uid == null) _devices.value = emptyList() else loadDevices(uid) }
        }
    }

    /** Opening the register sheet starts Firebase (iOS `configureIfNeeded` on appear). */
    fun prepareCloud() {
        onboarding.optIntoCloud()
        if (bootstrap.configureIfNeeded()) account.observe()
    }

    /** Debug "Developer demo (email)": a missing emulator account is created on the spot. */
    fun signInWithEmail(email: String, password: String) = runRegistration {
        check(bootstrap.configured.value) { "Cloud sync isn't available in this build" }
        account.signInWithEmail(email.trim(), password, createIfMissing = bootstrap.emulator != null)
        refreshState()
        subscriptionService.requestPurchasePrompt()
    }

    /** "Continue with Google" (iOS `signInGoogle`). [activity] hosts Credential Manager's account picker. */
    fun signInWithGoogle(activity: Context) = runRegistration {
        check(bootstrap.configured.value) { "Cloud sync isn't available in this build" }
        account.linkOrSignIn(google.credential(activity))
        refreshState()
        subscriptionService.requestPurchasePrompt()
    }

    /**
     * The one-step "Subscribe": Google sign-in, then Google Play's payment sheet. A new account whose payment
     * certainly did not happen is removed again ([SubscribeFlow]). [activity] hosts both system sheets.
     */
    fun subscribeWithGoogle(activity: Context) = runRegistration {
        check(bootstrap.configured.value) { "Cloud sync isn't available in this build" }
        val host = activity.findActivity() ?: error("No activity")
        subscribeResultRes = null
        val result = subscribeFlow.run(host) { google.credential(activity) }
        refreshState()
        subscribeResultRes = when (result) {
            SubscribeFlow.Result.Subscribed, SubscribeFlow.Result.SignedIn -> null
            SubscribeFlow.Result.NotAvailable -> R.string.subscribe_unavailable
            SubscribeFlow.Result.InProgress -> R.string.subscribe_in_progress
            is SubscribeFlow.Result.Declined -> if (result.accountRemoved) R.string.subscribe_failed_removed else R.string.subscribe_failed
        }
    }

    /** Opening the sheet loads the product so it can show the price and the free trial. */
    fun loadSubscriptionProduct() {
        viewModelScope.launch { subscriptionStore.load() }
    }

    fun reloadDevices() {
        val uid = user.value?.uid ?: return
        if (!_paused.value) viewModelScope.launch { loadDevices(uid) }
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

    /** Signs out of this device only: the cloud copy and the other devices are untouched. */
    fun signOut() {
        if (isSigningOut) return
        viewModelScope.launch {
            isSigningOut = true
            try {
                account.signOutKeepingLocalData()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                registerError = e.message ?: e.javaClass.simpleName
            } finally {
                isSigningOut = false
                refreshState()
            }
        }
    }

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

    private fun runRegistration(block: suspend () -> Unit) {
        if (isRegistering) return
        viewModelScope.launch {
            isRegistering = true
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: SocialSignInException) {
                when (e.kind) {
                    SocialSignInException.Kind.Cancelled -> Unit // the user closed the picker
                    SocialSignInException.Kind.MissingConfig -> registerErrorRes = R.string.account_auth_config_missing
                    SocialSignInException.Kind.MissingToken -> registerErrorRes = R.string.account_auth_google_token_missing
                    SocialSignInException.Kind.NoUser -> registerErrorRes = R.string.account_auth_no_user
                }
            } catch (e: Exception) {
                registerError = e.message ?: e.javaClass.simpleName
            } finally {
                isRegistering = false
            }
        }
    }
}
