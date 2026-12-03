package com.stoneofhope.stoneofhope.ui.account

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stoneofhope.stoneofhope.R
import com.stoneofhope.stoneofhope.ui.subscription.PRIVACY_URL
import com.stoneofhope.stoneofhope.ui.subscription.SubscribeButton
import com.stoneofhope.stoneofhope.ui.subscription.TERMS_URL
import com.stoneofhope.stoneofhope.ui.subscription.isOneMonthTrial
import com.stoneofhope.stoneofhope.ui.subscription.openUrl
import com.stoneofhope.stoneofhope.ui.subscription.subscriptionColors

/** The Account page without an active subscription (iOS `UnsubscribedAccountContent`). */
@Composable
internal fun UnsubscribedCards(
    accountDisplay: String?,
    statusNote: String?,
    price: String?,
    trialDays: Int?,
    /** This account\'s subscription has expired: the button reads "Renew". */
    isRenewal: Boolean,
    canSubscribe: Boolean,
    onSubscribe: () -> Unit,
) {
    val colors = subscriptionColors
    Card {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                CardTitle(stringResource(R.string.account_local_card_title), Modifier.weight(1f))
                Text(
                    stringResource(R.string.account_local_card_badge), color = colors.accent, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                    modifier = Modifier.background(colors.tint, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            Text(stringResource(R.string.account_local_card_body), fontSize = 15.sp, lineHeight = 24.sp, color = colors.text)
        }
    }
    Card {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CardTitle(stringResource(R.string.subscription_card_title))
                Text(stringResource(R.string.subscription_card_body), fontSize = 15.sp, lineHeight = 24.sp, color = colors.secondary)
                if (statusNote != null) Text(statusNote, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = colors.text)
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(
                    R.string.subscription_benefit_study, R.string.subscription_benefit_prayer,
                    R.string.subscription_benefit_sync, R.string.subscription_benefit_backup,
                ).forEach { benefit ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Check, null, tint = colors.accent, modifier = Modifier.size(22.dp))
                        Text(stringResource(benefit), fontSize = 16.sp, color = colors.text, modifier = Modifier.weight(1f))
                    }
                }
            }
            if (price != null) {
                Column(
                    Modifier.fillMaxWidth().testTag("subscribePrice"),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (trialDays != null) {
                        Text(
                            if (isOneMonthTrial(trialDays)) stringResource(R.string.subscribe_first_month_free) else stringResource(R.string.subscribe_trial_days, trialDays),
                            fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colors.accent,
                        )
                        // What is billed is the most prominent price line.
                        Text(stringResource(R.string.subscribe_price_after_trial, price), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.text)
                    } else {
                        Text(stringResource(R.string.subscribe_price, price), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colors.accent)
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SubscribeButton(stringResource(if (isRenewal) R.string.subscribe_renew else R.string.subscribe_action), canSubscribe, onSubscribe, "accountSubscribe")
                if (price != null) {
                    Text(
                        stringResource(if (trialDays != null) R.string.subscribe_disclosure_trial else R.string.subscribe_disclosure, price),
                        style = MaterialTheme.typography.bodySmall, color = colors.secondary,
                        modifier = Modifier.fillMaxWidth().testTag("subscribeDisclosure"),
                    )
                }
                if (accountDisplay != null) {
                    Text(
                        stringResource(R.string.subscribed_email, accountDisplay), fontSize = 16.sp, fontWeight = FontWeight.Bold,
                        color = colors.accent, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().testTag("accountEmail"),
                    )
                    listOf(R.string.login_email_hint, R.string.login_email_store_hint).forEach { hint ->
                        Text(
                            stringResource(hint), style = MaterialTheme.typography.bodySmall,
                            color = colors.secondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

/** Restore (only for someone who has subscribed before) / terms / privacy. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UnsubscribedFooter(showsRestore: Boolean, canRestore: Boolean, onRestore: () -> Unit) {
    val colors = subscriptionColors
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
            if (showsRestore) TextButton(onClick = onRestore, enabled = canRestore, modifier = Modifier.testTag("accountRestore")) { Text(stringResource(R.string.subscribe_restore), color = colors.accent) }
            TextButton(onClick = { openUrl(context, TERMS_URL) }) { Text(stringResource(R.string.terms_of_use), color = colors.accent) }
            TextButton(onClick = { openUrl(context, PRIVACY_URL) }) { Text(stringResource(R.string.privacy_policy), color = colors.accent) }
        }
    }
}

@Composable
private fun CardTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = subscriptionColors.accent)
}
