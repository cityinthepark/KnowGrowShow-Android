package com.stoneofhope.stoneofhope.ui.settings

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stoneofhope.stoneofhope.R
import com.stoneofhope.stoneofhope.data.church.ChurchProfile
import com.stoneofhope.stoneofhope.ui.notes.textStyle
import com.stoneofhope.stoneofhope.ui.theme.AppTheme
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * iOS `OnlineResourceDetailView`: name, logo, intro, one import button, the internet note, a
 * dimmed "Importing Sermons..." overlay and a result dialog. Also the church's website and YouTube
 * links, which iOS keeps in the profile but never shows (IOS_ISSUES M6), and the primary-church
 * chip (no iOS counterpart yet).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnlineResourceScreen(onBack: () -> Unit, viewModel: OnlineResourceViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var askPrimary by remember { mutableStateOf(false) }
    var confirmUnlink by remember { mutableStateOf(false) }
    val c = AppTheme.colors
    val context = LocalContext.current
    fun open(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
    // Leaving mid-import would cancel it; iOS's overlay blocks the page too.
    BackHandler(enabled = state.importing) {}

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().testTag("onlineResource")) {
            TopAppBar(
                title = { Text(stringResource(R.string.online_resources)) },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !state.importing) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                windowInsets = WindowInsets(0),
            )
            val profile = state.profile
            if (profile == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(16.dp),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surface0).padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            ChurchLogo(profile)
                            Spacer(Modifier.height(12.dp))
                            Text(profile.name, style = textStyle(20, weight = FontWeight.Bold), color = c.neutral100, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(8.dp))
                            if (state.followed) {
                                val ok = if (isSystemInDarkTheme()) Color(0xFF32D74B) else Color(0xFF1F9D55)
                                Row(
                                    Modifier.clip(RoundedCornerShape(999.dp)).background(ok.copy(alpha = 0.15f)).padding(horizontal = 10.dp, vertical = 4.dp).testTag("onlineLinked"),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Filled.Check, null, Modifier.size(14.dp), tint = ok)
                                    Text(stringResource(R.string.online_linked), style = textStyle(13, weight = FontWeight.SemiBold), color = ok, modifier = Modifier.padding(start = 4.dp))
                                }
                            } else {
                                Button(
                                    // With another church already primary the user chooses; the first one linked is primary by itself.
                                    onClick = { if (state.otherPrimary) askPrimary = true else viewModel.link(makePrimary = true) },
                                    enabled = !state.importing,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier.testTag("onlineLink"),
                                ) {
                                    Text(stringResource(R.string.online_link), fontWeight = FontWeight.SemiBold)
                                }
                            }
                            profile.intro?.let {
                                Text(it, style = textStyle(15), color = c.neutral90, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
                            }
                            if (profile.churchWebsite != null || profile.youtubeHomeLink != null) {
                                Column(Modifier.padding(top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.background)) {
                                    profile.churchWebsite?.let { url ->
                                        LinkRow(stringResource(R.string.online_website), profile, Modifier.testTag("onlineWebsite")) { open(url) }
                                    }
                                    if (profile.churchWebsite != null && profile.youtubeHomeLink != null) {
                                        HorizontalDivider(Modifier.padding(start = 62.dp), color = c.neutral90.copy(alpha = 0.2f))
                                    }
                                    profile.youtubeHomeLink?.let { url ->
                                        LinkRow(stringResource(R.string.online_youtube), profile, Modifier.testTag("onlineYouTube")) { open(url) }
                                    }
                                }
                            }
                            if (state.followed) {
                                Text(
                                    stringResource(R.string.online_auto_note),
                                    style = textStyle(13),
                                    color = c.neutral90,
                                    modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 10.dp).testTag("onlineAutoNote"),
                                )
                                TextButton(onClick = { confirmUnlink = true }, modifier = Modifier.padding(top = 4.dp).testTag("onlineUnlink")) {
                                    Text(stringResource(R.string.online_unlink), color = MaterialTheme.colorScheme.error, style = textStyle(16))
                                }
                            }
                        }
                        // The web's note sits at the bottom of the page, apart from the church.
                        Spacer(Modifier.weight(1f).heightIn(min = 28.dp))
                        HorizontalDivider(color = c.neutral90.copy(alpha = 0.2f))
                        Spacer(Modifier.height(24.dp))
                        AskCard()
                    }
                }
            }
        }

        if (state.importing) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f))
                    // Swallows taps so nothing behind the overlay reacts.
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .testTag("onlineImporting"),
                contentAlignment = Alignment.Center,
            ) {
                Surface(shape = RoundedCornerShape(12.dp), shadowElevation = 8.dp, color = c.surface0) {
                    Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.online_importing), color = c.neutral100)
                    }
                }
            }
        }
    }

    if (askPrimary) {
        AlertDialog(
            onDismissRequest = { askPrimary = false },
            title = { Text(stringResource(R.string.online_primary_prompt, state.profile?.name.orEmpty())) },
            confirmButton = {
                TextButton(onClick = { askPrimary = false; viewModel.link(makePrimary = true) }, modifier = Modifier.testTag("onlineLinkPrimary")) {
                    Text(stringResource(R.string.online_set_primary))
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { askPrimary = false }) { Text(stringResource(R.string.cancel)) }
                    TextButton(onClick = { askPrimary = false; viewModel.link(makePrimary = false) }, modifier = Modifier.testTag("onlineLinkOnly")) {
                        Text(stringResource(R.string.online_link_only))
                    }
                }
            },
        )
    }
    if (confirmUnlink) {
        AlertDialog(
            onDismissRequest = { confirmUnlink = false },
            title = { Text(stringResource(R.string.online_unlink_title)) },
            text = { Text(stringResource(R.string.online_unlink_message)) },
            confirmButton = {
                TextButton(onClick = { confirmUnlink = false; viewModel.unlink() }, modifier = Modifier.testTag("onlineUnlinkConfirm")) {
                    Text(stringResource(R.string.online_unlink), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmUnlink = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    state.message?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::dismissMessage,
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val text = message.counts?.let { (series, sermons) ->
                        stringResource(
                            message.text,
                            pluralStringResource(R.plurals.online_series_count, series, series),
                            pluralStringResource(R.plurals.online_sermon_count, sermons, sermons),
                        )
                    } ?: stringResource(message.text)
                    Text(text, modifier = Modifier.testTag("onlineImportMessage"))
                    message.retryHint?.let { Text(stringResource(it), style = textStyle(14), color = c.neutral90) }
                }
            },
            confirmButton = { TextButton(onClick = viewModel::dismissMessage) { Text(stringResource(R.string.ok)) } },
        )
    }
}

/** One outside link: a tinted round icon, the title and a chevron. */
@Composable
private fun LinkRow(text: String, profile: ChurchProfile, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChurchLogo(profile, 34.dp)
        Text(text, style = textStyle(15, weight = FontWeight.SemiBold), color = AppTheme.colors.neutral100, modifier = Modifier.padding(start = 12.dp).weight(1f))
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(20.dp), tint = AppTheme.colors.neutral90)
    }
}

/** Support's address with a subject and a template to fill in (same as iOS). */
private val REQUEST_MAIL = "mailto:support@stoneofhope.app?subject=" +
    java.net.URLEncoder.encode("Church Enrolment Request", "UTF-8").replace("+", "%20") + "&body=" +
    java.net.URLEncoder.encode(
        "Church name:\nCity / country:\nContact person:\nContact email or phone:\nChurch website:\nWhere the sermons are (YouTube / website / other):\nA short introduction to your church:\n",
        "UTF-8",
    ).replace("+", "%20")

/** The web's note for churches that are not in the app yet ("get in touch" opens an email). */
@Composable
private fun AskCard() {
    val c = AppTheme.colors
    val linkColor = MaterialTheme.colorScheme.primary
    val body = buildAnnotatedString {
        val styles = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
        val sentence = stringResource(R.string.online_ask_body, "\u0001")
        for (ch in sentence) when (ch) {
            '\u0001' -> withLink(LinkAnnotation.Url(REQUEST_MAIL, styles)) { append(stringResource(R.string.online_ask_link)) }
            else -> append(ch)
        }
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surface0).padding(16.dp).testTag("onlineAsk"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(stringResource(R.string.online_ask_title), style = textStyle(15, weight = FontWeight.Bold), color = c.neutral100)
        Text(body, style = textStyle(14), color = c.neutral90)
    }
}

/** Logos shipped with the app, by the profile's `logoImageName` (iOS asset names). */
@DrawableRes
private fun bundledLogo(name: String?): Int? = when (name) {
    "riversideLogo" -> R.drawable.riverside_logo_mark
    else -> null
}

/** The bundled logo, else `logoURL` (downloaded once per run, no image library). */
@Composable
private fun ChurchLogo(profile: ChurchProfile, size: androidx.compose.ui.unit.Dp = 84.dp) {
    val modifier = Modifier.size(size).clip(CircleShape).background(Color.White)
    val bundled = bundledLogo(profile.logoImageName)
    if (bundled != null) {
        Image(painterResource(bundled), contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
        return
    }
    val url = profile.logoURL ?: return
    val bitmap by produceState(RemoteLogos.cache[url], url) { if (value == null) value = RemoteLogos.load(url) }
    bitmap?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier) }
}

private object RemoteLogos {
    val cache = ConcurrentHashMap<String, ImageBitmap>()

    suspend fun load(url: String): ImageBitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.inputStream.use { BitmapFactory.decodeStream(it) }?.asImageBitmap()
            } finally {
                conn.disconnect()
            }
        }.getOrNull()?.also { cache[url] = it }
    }
}
