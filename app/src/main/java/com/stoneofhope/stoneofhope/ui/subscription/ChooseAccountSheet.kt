package com.stoneofhope.stoneofhope.ui.subscription

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stoneofhope.stoneofhope.R
import com.stoneofhope.stoneofhope.data.subscription.SubscribeFlow
import com.stoneofhope.stoneofhope.data.subscription.SubscribedAccount

/** "Pick a sign-in account" (iOS `ChooseAccountSheet`): the step between "Subscribe" and Google Play's payment sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChooseAccountSheet(
    kind: SubscribeFlow.Kind,
    trialDays: Int?,
    lastAccount: SubscribedAccount?,
    onApple: () -> Unit,
    onGoogle: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = subscriptionColors
    ModalBottomSheet(onDismissRequest = onCancel, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = colors.card) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp).testTag("chooseAccountSheet"),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringResource(R.string.choose_account_title), fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    color = colors.text, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() },
                )
                val subtitle = when {
                    kind == SubscribeFlow.Kind.Restore -> stringResource(R.string.choose_account_subtitle_restore)
                    trialDays == null -> stringResource(R.string.choose_account_subtitle)
                    isOneMonthTrial(trialDays) -> stringResource(R.string.choose_account_subtitle_first_month)
                    else -> stringResource(R.string.choose_account_subtitle_trial_days, trialDays)
                }
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.secondary, textAlign = TextAlign.Center)
            }

            val appleFill = if (colors.isDark) Color.White else Color.Black
            val appleInk = if (colors.isDark) Color.Black else Color.White
            Button(
                onClick = onApple, shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = appleFill, contentColor = appleInk),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("chooseApple"),
            ) {
                Icon(painterResource(R.drawable.ic_apple_logo), null, Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.choose_account_apple), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = onGoogle, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.5.dp, colors.outline),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.text),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("chooseGoogle"),
            ) {
                Image(painterResource(R.drawable.google_g), null, Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.account_register_google), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }

            Text(
                stringResource(R.string.login_email_store_hint), style = MaterialTheme.typography.bodySmall,
                color = colors.secondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )

            if (lastAccount != null) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.subscribe_last_email, accountDisplay(lastAccount.email, lastAccount.providerId)),
                        style = MaterialTheme.typography.bodyMedium, color = colors.text, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().background(colors.tint, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 10.dp).testTag("lastAccount"),
                    )
                    Text(
                        stringResource(R.string.subscribe_same_email_hint), style = MaterialTheme.typography.bodySmall,
                        color = colors.secondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            TextButton(onClick = onCancel, modifier = Modifier.testTag("chooseCancel")) {
                Text(stringResource(R.string.cancel), color = colors.accent, fontSize = 16.sp)
            }
            Text(consentText(colors.accent), style = MaterialTheme.typography.bodySmall, color = colors.secondary, textAlign = TextAlign.Center)
        }
    }
}

/** "someone@example.com (Google)". */
@Composable
fun accountDisplay(email: String, providerId: String): String {
    val provider = when (providerId) {
        "google.com" -> "Google"
        "apple.com" -> "Apple"
        else -> stringResource(R.string.account_email)
    }
    return stringResource(R.string.subscribe_account_display, email, provider)
}

/** "By continuing you agree to the Terms of Use and Privacy Policy." with both names as links. */
@Composable
private fun consentText(linkColor: Color) = buildAnnotatedString {
    val styles = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
    val terms = stringResource(R.string.terms_of_use)
    val privacy = stringResource(R.string.privacy_policy)
    val sentence = stringResource(R.string.choose_account_consent, "\u0001", "\u0002")
    for (c in sentence) when (c) {
        '\u0001' -> withLink(LinkAnnotation.Url(TERMS_URL, styles)) { append(terms) }
        '\u0002' -> withLink(LinkAnnotation.Url(PRIVACY_URL, styles)) { append(privacy) }
        else -> append(c)
    }
}
