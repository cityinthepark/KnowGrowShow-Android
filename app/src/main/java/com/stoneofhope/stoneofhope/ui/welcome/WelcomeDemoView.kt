package com.stoneofhope.stoneofhope.ui.welcome

import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stoneofhope.stoneofhope.R
import com.stoneofhope.stoneofhope.ui.theme.AppTheme
import kotlinx.coroutines.delay

/** iOS `WelcomeDemo`: the animated pictures on the Welcome pages, one step each (before → after). */
enum class WelcomeDemo(@param:StringRes val title: Int, @param:StringRes val subtitle: Int? = null) {
    Verse(R.string.welcome_verse_title, R.string.welcome_verse_more),
    Photo(R.string.welcome_photo_title),
    Sermons(R.string.welcome_sermons_title),
}

/** The picture is laid out at this size and scaled down to fit smaller screens. */
private const val CanvasWidth = 322f
private const val CanvasHeight = 540f

/** Plays once when its page shows; tap to replay. */
@Composable
fun WelcomeDemoView(demo: WelcomeDemo, isActive: Boolean, modifier: Modifier = Modifier) {
    var run by remember { mutableIntStateOf(0) }
    var typed by remember { mutableIntStateOf(0) }
    var isResult by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    val scan = remember { Animatable(0f) }
    val context = LocalContext.current
    val typedText = "v1 " + stringResource(R.string.welcome_sample_comment)

    LaunchedEffect(isActive, run) {
        typed = 0
        isResult = false
        pressed = false
        scan.snapTo(0f)
        if (!isActive) return@LaunchedEffect
        if (Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f) {
            isResult = true
            return@LaunchedEffect
        }
        delay(400)
        when (demo) {
            WelcomeDemo.Verse -> {
                for (count in 1..typedText.length) {
                    typed = count
                    delay(90)
                }
                delay(700)
            }
            WelcomeDemo.Photo -> {
                scan.animateTo(1f, tween(1500, easing = FastOutSlowInEasing))
                delay(200)
            }
            WelcomeDemo.Sermons -> {
                delay(700)
                pressed = true
                delay(200)
                pressed = false
                delay(500)
            }
        }
        isResult = true
    }

    val title = stringResource(demo.title)
    val replay = stringResource(R.string.demo_replay)
    BoxWithConstraints(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(demoBackground())
            .clickable { run++ }
            .clearAndSetSemantics {
                contentDescription = title
                onClick(label = replay) { run++; true }
            },
        contentAlignment = Alignment.Center,
    ) {
        val scale = minOf(1f, maxWidth.value / CanvasWidth, maxHeight.value / CanvasHeight)
        val density = LocalDensity.current
        // An illustration with fixed geometry: its text does not follow the font size setting.
        CompositionLocalProvider(
            LocalDensity provides Density(density.density, fontScale = 1f),
            LocalTextStyle provides LocalTextStyle.current.copy(color = AppTheme.colors.neutral90),
        ) {
            Column(
                Modifier.requiredSize(CanvasWidth.dp, CanvasHeight.dp).scale(scale).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(if (demo == WelcomeDemo.Sermons) 10.dp else 14.dp),
            ) {
                when (demo) {
                    WelcomeDemo.Verse -> VerseDemo(typedText.take(typed), isResult)
                    WelcomeDemo.Photo -> PhotoDemo(scan.value, isResult)
                    WelcomeDemo.Sermons -> SermonsDemo(pressed, isResult)
                }
            }
        }
    }
}

@Composable
private fun isDark(): Boolean = AppTheme.colors.surface0.luminance() < 0.5f

@Composable
private fun demoBackground(): Color = if (isDark()) Color(0xFF121214) else Color(0xFFEEF1EE)

@Composable
private fun cardColor(): Color = if (isDark()) Color(0xFF2A2B2E) else Color.White

private val VerseTint = Color(0xFF9C4DCC)
private val SermonTint = Color(0xFFE59500)

@Composable
private fun Chip(text: String, tint: Color = VerseTint) {
    Text(
        text,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.background(tint.copy(alpha = 0.14f), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** Fades a piece in from just below, after [delayMillis]. */
@Composable
private fun rise(delayMillis: Int): Modifier {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val progress by animateFloatAsState(if (shown) 1f else 0f, tween(500, delayMillis), label = "rise")
    return Modifier.graphicsLayer {
        alpha = progress
        translationY = (1f - progress) * 14.dp.toPx()
    }
}

@Composable
private fun ColumnScope.VerseDemo(typed: String, isResult: Boolean) {
    Chip("✝️ " + stringResource(R.string.welcome_sample_chapter))
    if (isResult) {
        Column(
            rise(0).fillMaxWidth().background(cardColor(), RoundedCornerShape(14.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Chip("✝️ " + stringResource(R.string.welcome_sample_verse_ref))
            Text(stringResource(R.string.welcome_sample_verse), fontSize = 18.sp, lineHeight = 27.sp, modifier = rise(150))
            HorizontalDivider()
            Row(rise(450), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(18.dp))
                Text(stringResource(R.string.welcome_sample_comment), fontSize = 18.sp)
            }
        }
    } else {
        val accent = AppTheme.colors.blue100
        val shape = RoundedCornerShape(14.dp)
        Row(
            Modifier.padding(top = 40.dp).fillMaxWidth().heightIn(min = 72.dp)
                .background(cardColor(), shape).border(2.dp, accent, shape).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold)) { append(typed.take(2)) }
                    append(typed.drop(2))
                },
                fontSize = 24.sp,
            )
            Spacer(Modifier.padding(start = 2.dp).width(2.dp).height(28.dp).background(accent))
        }
    }
}

@Composable
private fun Slide(modifier: Modifier) {
    Image(
        painterResource(R.drawable.welcome_slide), contentDescription = null,
        modifier = modifier.clip(RoundedCornerShape(12.dp)),
        contentScale = ContentScale.FillWidth,
    )
}

@Composable
private fun ColumnScope.PhotoDemo(scan: Float, isResult: Boolean) {
    if (isResult) {
        Chip(stringResource(R.string.label_sermon_note), SermonTint)
        Slide(rise(0).align(Alignment.CenterHorizontally).width(200.dp))
        // The slide's own words, as the app would read them, so they are not translated.
        Column(
            rise(300).fillMaxWidth().background(cardColor(), RoundedCornerShape(14.dp)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            SlideText("Hebrews 5:1-10", FontWeight.Bold)
            SlideText("Summary Statement:\nThis passage highlights Jesus' appointment as the High Priest, illustrating the qualities and experiences necessary to mediate between God and humanity, serving with compassion grounded in His own suffering.")
            SlideText("Outline:\n1. The Compassion of the Priest – 5:1-3\n2. The Calling of the Priest – 5:4-6\n3. The Completion of the Priest – 5:7-10")
        }
    } else {
        val accent = AppTheme.colors.blue100
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Slide(
                Modifier.fillMaxWidth().drawWithContent {
                    drawContent()
                    val inset = 8.dp.toPx()
                    drawRoundRect(
                        accent,
                        topLeft = Offset(inset, size.height * (0.02f + 0.94f * scan)),
                        size = Size(size.width - inset * 2, 3.dp.toPx()),
                        cornerRadius = CornerRadius(2.dp.toPx()),
                    )
                }
            )
        }
    }
}

@Composable
private fun SlideText(text: String, weight: FontWeight = FontWeight.Normal) {
    Text(text, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = weight)
}

@Composable
private fun ColumnScope.SermonsDemo(pressed: Boolean, isResult: Boolean) {
    if (isResult) {
        Chip("✝️ " + stringResource(R.string.welcome_sample_chapter))
        Year("2024")
        SermonRow("Matthew 5:43-48", "Be Perfect?", "Jan 14, 2024", 0)
        SermonRow("Matthew 5:33-42", "Living A Life of Sincerity and Surrender", "Jan 7, 2024", 1)
        Year("2023")
        SermonRow("Matthew 5:21-23", "The True Intent of the Law", "Dec 10, 2023", 2)
        SermonRow("Matthew 5:1-12", "The Beatitudes", "Nov 26, 2023", 3)
    } else {
        val buttonScale by animateFloatAsState(if (pressed) 0.9f else 1f, tween(200), label = "press")
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Row(
                Modifier.fillMaxWidth().background(cardColor(), RoundedCornerShape(16.dp)).padding(horizontal = 20.dp, vertical = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(R.string.welcome_sample_chapter), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    stringResource(R.string.card_sermons),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AppTheme.colors.surface0,
                    modifier = Modifier.scale(buttonScale).background(AppTheme.colors.blue100, CircleShape)
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun Year(text: String) {
    Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AppTheme.colors.neutral50)
}

/** Sample sermons from a public church library, shown as published. */
@Composable
private fun SermonRow(reference: String, title: String, date: String, order: Int) {
    val accent = AppTheme.colors.blue100
    val secondary = AppTheme.colors.neutral50
    Column(
        rise(order * 150).fillMaxWidth().background(cardColor(), RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(reference, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, color = accent)
            Text(date, fontSize = 13.sp, lineHeight = 16.sp, color = secondary)
        }
        Text(title, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = accent, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("Brent Smith", fontSize = 13.sp, lineHeight = 16.sp, color = secondary)
    }
}
