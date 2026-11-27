package com.stoneofhope.stoneofhope.ui.subscription

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.core.net.toUri
import com.stoneofhope.stoneofhope.data.subscription.SUBSCRIPTION_PRODUCT_ID

/** Google Play's "manage this subscription" page (iOS opens the App Store's panel). */
fun manageSubscriptionUrl(packageName: String) =
    "https://play.google.com/store/account/subscriptions?sku=$SUBSCRIPTION_PRODUCT_ID&package=$packageName"

internal const val PRIVACY_URL = "https://stoneofhope.app/privacy.html"
internal const val TERMS_URL = "https://stoneofhope.app/terms.html"

internal fun openUrl(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** A trial of one calendar month reads "first month free". */
fun isOneMonthTrial(days: Int) = days in 28..31
