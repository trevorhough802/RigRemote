package app.rigremote.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rigremote.community.Leaderboard
import app.rigremote.community.Presence
import app.rigremote.community.Ranked
import app.rigremote.data.MAX_COMMUNITY_NAME

private enum class Pane { BOARD, GLOBE }

private val Gold = Color(0xFFFFD166)
private val Silver = Color(0xFFC9D1E0)
private val Bronze = Color(0xFFE29A6B)

/** Leaderboard and live globe. Each part only exists while it's turned on in Settings. */
@Composable
fun CommunityScreen(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    var pane by rememberSaveable { mutableStateOf(Pane.BOARD) }
    val panes = buildList {
        if (settings.showLeaderboard) add(Pane.BOARD to "Leaderboard")
        if (settings.showGlobe) add(Pane.GLOBE to "Live globe")
    }
    if (panes.isEmpty()) return
    val user by vm.cloudUser.collectAsStateWithLifecycle()
    if (!vm.community.isPreview && user == null) {
        SignInCard(vm)
        return
    }
    val shown = if (panes.any { it.first == pane }) pane else panes.first().first

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        if (panes.size > 1) {
            Segmented(panes, shown, { pane = it }, Modifier.fillMaxWidth().padding(top = 4.dp))
            Spacer(Modifier.height(12.dp))
        }
        if (vm.community.isPreview) PreviewNote()
        AnimatedContent(shown, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "pane") { p ->
            when (p) {
                Pane.BOARD -> LeaderboardPane(vm)
                Pane.GLOBE -> GlobePane(vm)
            }
        }
    }
}

@Composable
private fun PreviewNote() {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Palette.Cool.copy(alpha = 0.08f))
            .border(1.dp, Palette.Cool.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(RigIcons.Info, null, tint = Palette.Cool, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            "Preview with sample people. Nothing about you is sent anywhere.",
            style = MaterialTheme.typography.bodySmall, color = Palette.TextMid,
        )
    }
}

// ---------------------------------------------------------------- leaderboard

@Composable
private fun LeaderboardPane(vm: MainViewModel) {
    val board by vm.leaderboard.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val st by vm.state.collectAsStateWithLifecycle()
    val tap = rememberTap()
    val b = board ?: run {
        Box(Modifier.fillMaxSize().padding(top = 60.dp), contentAlignment = Alignment.TopCenter) {
            Text("Loading the leaderboard…", style = MaterialTheme.typography.bodyMedium, color = Palette.TextMid)
        }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).tabContentPadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        YourRankCard(b, joined = settings.joinLeaderboard, knowsDabs = st.analytics != null)

        Column {
            Eyebrow("Top ${b.top.size}", Modifier.padding(start = 4.dp, bottom = 8.dp))
            Panel(padding = PaddingValues(6.dp)) {
                b.top.forEach { BoardRow(it, you = b.you) }
            }
        }

        Column {
            Eyebrow("Around you", Modifier.padding(start = 4.dp, bottom = 8.dp))
            Panel(padding = PaddingValues(6.dp)) {
                when {
                    !settings.joinLeaderboard -> EmptyAround(
                        "You're not on the leaderboard",
                        "Join to see the five people just ahead of you and the five just behind.",
                        "Join leaderboard",
                    ) { tap.confirm(); vm.setJoinLeaderboard(true) }
                    b.you == null && !vm.community.isPreview && settings.lastDabs != null -> EmptyAround("Saving your entry…", "You'll appear here in a moment.", null) {}
                    b.you == null -> EmptyAround("Connect your rig", "Your rank appears once the app has read your dab count from the rig.", null) {}
                    else -> b.aroundYou.forEach { BoardRow(it, you = b.you, showGap = true) }
                }
            }
        }

        Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            ToggleRow(
                "Include me", settings.joinLeaderboard,
                subtitle = "Shows your name and total dab count to others",
                icon = RigIcons.User, iconTint = Palette.Ember,
            ) { vm.setJoinLeaderboard(it) }
        }
        Text(
            "To hide the leaderboard completely, go to Settings → Community.",
            style = MaterialTheme.typography.bodySmall, color = Palette.TextLo,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun YourRankCard(b: Leaderboard, joined: Boolean, knowsDabs: Boolean) {
    Panel(highlight = Brush.linearGradient(listOf(Palette.Ember.copy(alpha = 0.16f), Color.Transparent))) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(Palette.Ember.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) { Icon(RigIcons.Trophy, null, tint = Palette.Ember, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Eyebrow("Your rank")
                Spacer(Modifier.height(2.dp))
                val you = b.you
                if (you != null) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("#${"%,d".format(you.rank)}", style = Numeric.merge(MaterialTheme.typography.headlineMedium))
                        Spacer(Modifier.width(6.dp))
                        Text("of ${"%,d".format(b.totalPlayers)}", style = MaterialTheme.typography.bodyMedium, color = Palette.TextMid, modifier = Modifier.padding(bottom = 4.dp))
                    }
                } else {
                    Text(
                        when { !joined -> "Not taking part"; !knowsDabs -> "Waiting for your rig"; else -> "—" },
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
            }
            b.you?.let {
                Column(horizontalAlignment = Alignment.End) {
                    Text("%,d".format(it.player.dabs), style = Numeric.merge(MaterialTheme.typography.titleLarge))
                    Text("dabs", style = MaterialTheme.typography.bodySmall, color = Palette.TextMid)
                }
            }
        }
    }
}

@Composable
private fun BoardRow(r: Ranked, you: Ranked?, showGap: Boolean = false) {
    val me = r.player.isYou
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .then(if (me) Modifier.background(Brush.horizontalGradient(listOf(Palette.Ember.copy(alpha = 0.22f), Palette.EmberDeep.copy(alpha = 0.10f)))) else Modifier)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RankBadge(r.rank, me)
        Spacer(Modifier.width(12.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                r.player.name,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = if (me) FontWeight.Bold else FontWeight.Medium),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (me) {
                Spacer(Modifier.width(8.dp))
                Text(
                    "YOU",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = Palette.Bg,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Palette.Ember).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
        }
        if (showGap && !me && you != null) {
            val gap = r.player.dabs - you.player.dabs
            Text(
                if (gap >= 0) "+%,d".format(gap) else "−%,d".format(-gap),
                style = Numeric.merge(MaterialTheme.typography.bodySmall),
                color = if (gap > 0) Palette.TextLo else Palette.Ok.copy(alpha = 0.8f),
                modifier = Modifier.padding(end = 10.dp),
            )
        }
        Text(
            "%,d".format(r.player.dabs),
            style = Numeric.merge(MaterialTheme.typography.titleSmall),
            color = if (me) Palette.TextHi else Palette.TextMid,
            modifier = Modifier.widthIn(min = 52.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
    }
}

@Composable
private fun RankBadge(rank: Int, me: Boolean) {
    val medal = when (rank) { 1 -> Gold; 2 -> Silver; 3 -> Bronze; else -> null }
    Box(
        Modifier
            .size(width = 40.dp, height = 28.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(medal?.copy(alpha = 0.16f) ?: if (me) Palette.Ember.copy(alpha = 0.18f) else Palette.Surface3.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (rank > 9_999) "9k+" else rank.toString(),
            style = Numeric.merge(MaterialTheme.typography.labelLarge),
            color = medal ?: if (me) Palette.EmberLight else Palette.TextMid,
        )
    }
}

@Composable
private fun ColumnScope.EmptyAround(title: String, body: String, action: String?, onAction: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(body, style = MaterialTheme.typography.bodySmall, color = Palette.TextMid, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(12.dp))
            RigButton(action, onAction, kind = ButtonKind.Primary, haptic = {})
        }
    }
}

// ---------------------------------------------------------------- globe

@Composable
private fun GlobePane(vm: MainViewModel) {
    val presence by remember { vm.community.presence() }.collectAsStateWithLifecycle(Presence(0, 0, emptyList()))
    val settings by vm.settings.collectAsStateWithLifecycle()
    val joinGlobe = rememberJoinGlobe(vm)

    Column(Modifier.fillMaxSize().tabContentPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CountCard("Online now", presence.online, Palette.Ok, Modifier.weight(1f))
            CountCard("In a session", presence.inSession, Palette.Ember, Modifier.weight(1f), glow = true)
        }
        Panel(Modifier.weight(1f), padding = PaddingValues(0.dp), shape = RoundedCornerShape(28.dp)) {
            Globe(presence.pins, Modifier.fillMaxSize())
        }
        Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            ToggleRow(
                "Show me while I dab", settings.joinGlobe,
                subtitle = "A rounded location (about 25 km), only during a session",
                icon = RigIcons.Globe, iconTint = Palette.Cool,
            ) { joinGlobe(it) }
        }
    }
}

/**
 * Turning "show me on the globe" on asks for approximate location when the live community is on
 * (the preview never uses it). Without permission you still count as online, just without a pin.
 */
@Composable
private fun rememberJoinGlobe(vm: MainViewModel): (Boolean) -> Unit {
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { }
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember(vm) {
        { on: Boolean ->
            vm.setJoinGlobe(on)
            val granted = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            if (on && !vm.community.isPreview && !granted) ask.launch(android.Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }
}

@Composable
private fun SignInCard(vm: MainViewModel) {
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    var note by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).tabContentPadding(), verticalArrangement = Arrangement.Center) {
        Panel(highlight = Brush.linearGradient(listOf(Palette.Cool.copy(alpha = 0.14f), Color.Transparent))) {
            Box(
                Modifier.size(52.dp).clip(CircleShape).background(Palette.Cool.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) { Icon(RigIcons.Globe, null, tint = Palette.Cool, modifier = Modifier.size(26.dp)) }
            Spacer(Modifier.height(16.dp))
            Text("Join the community", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(6.dp))
            Text(
                "Sign in with Google to see the live leaderboard and globe. You choose what's shared: " +
                    "your name and dab count, and only if you turn it on, a rounded location during a session.",
                style = MaterialTheme.typography.bodyMedium, color = Palette.TextMid,
            )
            Spacer(Modifier.height(18.dp))
            RigButton(
                "Sign in with Google",
                { activity?.let { vm.signIn(it, { m -> note = m }, { }) } },
                Modifier.fillMaxWidth(), kind = ButtonKind.Primary, icon = RigIcons.User, enabled = vm.cloud.canSignIn,
            )
            note?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.TextMid)
            }
        }
    }
}

@Composable
private fun CountCard(label: String, value: Int, color: Color, modifier: Modifier, glow: Boolean = false) {
    Panel(modifier, padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) {
                if (glow) Box(Modifier.size(16.dp).clip(CircleShape).background(color.copy(alpha = 0.25f)))
                Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            }
            Spacer(Modifier.width(8.dp))
            Eyebrow(label)
        }
        Spacer(Modifier.height(6.dp))
        AnimatedContent(value, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "count") {
            Text("%,d".format(it), style = Numeric.merge(MaterialTheme.typography.headlineMedium))
        }
    }
}

// ---------------------------------------------------------------- settings group

/** Settings → Community: hide each part entirely, or just leave it. */
@Composable
fun CommunitySettings(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val name by vm.communityName.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }

    ToggleRow(
        "Show leaderboard", settings.showLeaderboard,
        subtitle = if (settings.showLeaderboard) "Turning this off also takes you off the leaderboard" else "Hidden, and you're not on it",
        icon = RigIcons.Trophy, iconTint = Palette.Warn,
    ) { vm.setShowLeaderboard(it) }
    Divider()
    ToggleRow(
        "Include me on the leaderboard", settings.joinLeaderboard, enabled = settings.showLeaderboard,
        subtitle = "Your name and total dab count",
        icon = RigIcons.User, iconTint = Palette.Ember,
    ) { vm.setJoinLeaderboard(it) }
    Divider()
    ToggleRow(
        "Show live globe", settings.showGlobe,
        subtitle = if (settings.showGlobe) "Turning this off also takes you off the globe" else "Hidden, and you're not on it",
        icon = RigIcons.Globe, iconTint = Palette.Cool,
    ) { vm.setShowGlobe(it) }
    Divider()
    val joinGlobe = rememberJoinGlobe(vm)
    ToggleRow(
        "Show me on the globe", settings.joinGlobe, enabled = settings.showGlobe,
        subtitle = "A rounded location, only while a session runs",
        icon = RigIcons.Target, iconTint = Palette.Cool,
    ) { joinGlobe(it) }
    Divider()
    SettingRow("Display name", subtitle = name, icon = RigIcons.Pencil, iconTint = Palette.TextMid, onClick = { editing = true }) {
        Icon(RigIcons.Chevron, null, tint = Palette.TextLo, modifier = Modifier.size(18.dp))
    }

    if (editing) {
        var text by remember { mutableStateOf(settings.communityName ?: "") }
        AlertDialog(
            onDismissRequest = { editing = false },
            containerColor = Palette.Surface2,
            shape = RoundedCornerShape(28.dp),
            title = { Text("Display name", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        text, { text = it.take(MAX_COMMUNITY_NAME) }, singleLine = true,
                        label = { Text("Name (${text.length}/$MAX_COMMUNITY_NAME)") },
                        placeholder = { Text(name) },
                        shape = RoundedCornerShape(16.dp), colors = rigFieldColors(),
                    )
                    Text("Leave empty to use your rig's name.", style = MaterialTheme.typography.bodySmall, color = Palette.TextLo)
                }
            },
            confirmButton = { RigButton("Save", { vm.setCommunityName(text); editing = false }, kind = ButtonKind.Primary) },
            dismissButton = { RigButton("Cancel", { editing = false }, kind = ButtonKind.Ghost) },
        )
    }
}
