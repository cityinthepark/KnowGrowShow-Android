package com.stoneofhope.stoneofhope

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.stoneofhope.stoneofhope.data.bible.text.CuvUserVerseRepair
import com.stoneofhope.stoneofhope.data.remote.firestore.FirebaseBootstrap
import com.stoneofhope.stoneofhope.data.settings.OnboardingPreferences
import com.stoneofhope.stoneofhope.data.sync.ApplicationScope
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionService
import com.stoneofhope.stoneofhope.data.sync.SyncTriggers
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@HiltAndroidApp
class StoneOfHopeApplication : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var firebase: FirebaseBootstrap
    @Inject lateinit var onboarding: OnboardingPreferences
    @Inject lateinit var syncTriggers: SyncTriggers
    @Inject lateinit var subscription: SubscriptionService
    @Inject lateinit var subscriptionNotifier: com.stoneofhope.stoneofhope.data.subscription.SubscriptionNotifier
    @Inject lateinit var subscribedAccountRecorder: com.stoneofhope.stoneofhope.data.subscription.SubscribedAccountRecorder
    @Inject lateinit var subscriptionStore: com.stoneofhope.stoneofhope.data.subscription.SubscriptionStore
    @Inject lateinit var cuvRepair: CuvUserVerseRepair
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        // Like iOS: only users who opted into cloud sync start Firebase at launch.
        if (onboarding.shouldConfigureFirebaseOnLaunch) firebase.configureIfNeeded()
        subscription.start()
        subscriptionStore.start()
        subscriptionNotifier.start()
        subscribedAccountRecorder.start()
        syncTriggers.start()
        // iOS `repairCUVVersificationIfNeeded`: once, fix verses frozen from the old CUV text.
        appScope.launch { cuvRepair.runIfNeeded() }
    }
}
