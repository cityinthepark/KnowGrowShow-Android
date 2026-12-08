package com.stoneofhope.stoneofhope.ui.welcome

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.stoneofhope.stoneofhope.R
import com.stoneofhope.stoneofhope.ui.theme.AppTheme
import kotlinx.coroutines.launch

private object LegalUrls {
    const val Privacy = "https://stoneofhope.app/privacy.html"
    const val Terms = "https://stoneofhope.app/terms.html"
}

/**
 * First-launch carousel (iOS `WelcomeOnboardingView`): an intro page, one page per animated demo, then the choice
 * between cross-device sync and this device only. Shown until a choice is made.
 */
@Composable
fun WelcomeScreen(
    onContinueLocal: () -> Unit,
    onContinueRegister: () -> Unit,
) {
    val finalPage = WelcomeDemo.entries.size + 1 // the intro, then the demos
    val pagerState = rememberPagerState(pageCount = { finalPage + 1 })
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    fun open(url: String) = context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))

    Box(Modifier.fillMaxSize().background(pageColor()).safeDrawingPadding()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HorizontalPager(state = pagerState, modifier = Modifier.weight(1f).testTag("welcomePager")) { page ->
            if (page == 0) {
                IntroPage()
            } else if (page < finalPage) {
                DemoPage(WelcomeDemo.entries[page - 1], isActive = pagerState.currentPage == page)
            } else {
                SyncChoicePage(
                    onContinueLocal = onContinueLocal,
                    onContinueRegister = onContinueRegister,
                    onOpenTerms = { open(LegalUrls.Terms) },
                    onOpenPrivacy = { open(LegalUrls.Privacy) },
                )
            }
        }
        PageDots(count = finalPage + 1, current = pagerState.currentPage)
        // Stays in the layout on the final page so pages don't change height while swiping.
        if (pagerState.currentPage < finalPage) {
            AccentButton(stringResource(R.string.welcome_continue), Modifier.padding(horizontal = 20.dp).testTag("welcomeContinue")) {
                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
            }
        } else {
            Spacer(Modifier.height(ButtonHeight))
        }
    }
    if (pagerState.currentPage < finalPage) {
        TextButton(
            onClick = { scope.launch { pagerState.animateScrollToPage(finalPage) } },
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 12.dp).testTag("welcomeSkip"),
        ) { Text(stringResource(R.string.welcome_skip), color = AppTheme.colors.blue100) }
    }
    }
}

/** What the app is, in one line. */
@Composable
private fun IntroPage() {
    // Top padding clears Skip.
    Box(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 52.dp, bottom = 12.dp)) {
        Column(
            Modifier.fillMaxSize().background(AppTheme.colors.surface0, RoundedCornerShape(24.dp))
                .verticalScroll(rememberScrollState()).padding(26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterVertically),
        ) {
            Image(
                painterResource(R.drawable.welcome_logo), contentDescription = null,
                modifier = Modifier.size(112.dp).clip(RoundedCornerShape(26.dp)),
            )
            Text(
                "Stone of Hope",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = AppTheme.colors.blue100,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.welcome_intro_line),
                style = MaterialTheme.typography.titleLarge,
                fontFamily = FontFamily.Serif,
                color = AppTheme.colors.neutral90,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** The animated demo and its caption together on one card. */
@Composable
private fun DemoPage(demo: WelcomeDemo, isActive: Boolean) {
    Box(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 52.dp, bottom = 12.dp)) {
        Card(Modifier.fillMaxHeight().padding(16.dp), spacing = 18) {
            // The caption is measured first; the demo takes what is left.
            WelcomeDemoView(demo, isActive, Modifier.weight(1f).fillMaxWidth())
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Headline(stringResource(demo.title))
                demo.subtitle?.let {
                    Text(
                        stringResource(it),
                        style = MaterialTheme.typography.bodyMedium,
                        color = AppTheme.colors.neutral90,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** Icon, title and choices on a card, with the legal footer underneath. */
@Composable
private fun SyncChoicePage(
    onContinueLocal: () -> Unit,
    onContinueRegister: () -> Unit,
    onOpenTerms: () -> Unit,
    onOpenPrivacy: () -> Unit,
) {
    // The card sits in the middle and the legal footer at the bottom; both scroll when they do not fit.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(1.dp))
            Card(Modifier.padding(horizontal = 20.dp, vertical = 28.dp), spacing = 16) {
                Icon(Icons.Outlined.CloudSync, null, Modifier.size(64.dp), tint = AppTheme.colors.blue100)
                Headline(stringResource(R.string.welcome_sync_choice_headline))
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AccentButton(stringResource(R.string.welcome_sync_choice_register), Modifier.testTag("welcomeRegister"), onContinueRegister)
                    Text(
                        stringResource(R.string.welcome_sync_choice_or),
                        style = MaterialTheme.typography.bodyMedium,
                        color = AppTheme.colors.neutral90,
                    )
                    OutlinedButton(
                        onClick = onContinueLocal,
                        shape = ButtonShape,
                        border = BorderStroke(1.5.dp, AppTheme.colors.blue100),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AppTheme.colors.blue100),
                        modifier = Modifier.fillMaxWidth().heightIn(min = ButtonHeight).testTag("welcomeLocal"),
                    ) {
                        ButtonLabel(stringResource(R.string.welcome_sync_choice_local))
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = stringResource(R.string.legal_consent_prefix),
                    style = MaterialTheme.typography.bodyMedium,
                    color = AppTheme.colors.neutral90,
                    textAlign = TextAlign.Center,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onOpenTerms) {
                        Text(stringResource(R.string.terms_of_use), style = MaterialTheme.typography.bodyMedium, textDecoration = TextDecoration.Underline)
                    }
                    Text(
                        text = stringResource(R.string.legal_consent_middle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = AppTheme.colors.neutral90,
                    )
                    TextButton(onClick = onOpenPrivacy) {
                        Text(stringResource(R.string.privacy_policy), style = MaterialTheme.typography.bodyMedium, textDecoration = TextDecoration.Underline)
                    }
                }
            }
        }
    }
}

// Same look as the account / subscription screens: pale page, white cards, deep blue accent.

private val ButtonHeight = 52.dp
private val ButtonShape = RoundedCornerShape(14.dp)

@Composable
private fun pageColor(): Color =
    if (AppTheme.colors.surface0.luminance() > 0.5f) Color(0xFFF1F4F8) else AppTheme.colors.pageBackground

@Composable
private fun Card(padding: Modifier, spacing: Int, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(AppTheme.colors.surface0, RoundedCornerShape(24.dp)).then(padding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.dp),
        content = content,
    )
}

@Composable
private fun Headline(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        color = AppTheme.colors.blue100,
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun AccentButton(text: String, modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = ButtonShape,
        // The accent is light in dark mode, so its text is the card colour in both.
        colors = ButtonDefaults.buttonColors(containerColor = AppTheme.colors.blue100, contentColor = AppTheme.colors.surface0),
        modifier = modifier.fillMaxWidth().heightIn(min = ButtonHeight),
    ) {
        ButtonLabel(text)
    }
}

@Composable
private fun ButtonLabel(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
}

/** Page indicator: the current page is a wider capsule. */
@Composable
private fun PageDots(count: Int, current: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(count) { index ->
            Box(
                Modifier
                    .height(8.dp)
                    .width(if (index == current) 22.dp else 8.dp)
                    .background(
                        if (index == current) AppTheme.colors.blue100 else AppTheme.colors.neutral50.copy(alpha = 0.5f),
                        CircleShape,
                    )
            )
        }
    }
}
