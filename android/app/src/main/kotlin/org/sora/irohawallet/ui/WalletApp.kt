package org.sora.irohawallet.ui

import android.os.LocaleList
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import org.sora.irohawallet.AppEnvironment
import org.sora.irohawallet.core.Ability
import org.sora.irohawallet.core.ActionModel
import org.sora.irohawallet.core.ActionStep
import org.sora.irohawallet.core.AppModel
import org.sora.irohawallet.core.Bip39
import org.sora.irohawallet.core.ConnectModel
import org.sora.irohawallet.core.Connection
import org.sora.irohawallet.core.EndpointIdentity
import org.sora.irohawallet.core.LoadModel
import org.sora.irohawallet.core.MeetingModel
import org.sora.irohawallet.core.SavedWallet
import org.sora.irohawallet.core.WalletLink
import org.sora.irohawallet.core.WalletSession
import org.sora.irohawallet.design.Copy
import org.sora.irohawallet.design.CrestSize
import org.sora.irohawallet.design.HelperText
import org.sora.irohawallet.design.KamonCrest
import org.sora.irohawallet.design.LabelText
import org.sora.irohawallet.design.LineIcon
import org.sora.irohawallet.design.SELECTED_TINT_ALPHA
import org.sora.irohawallet.design.SakuraLayer
import org.sora.irohawallet.design.StatusBadge
import org.sora.irohawallet.design.ThemeChoice
import org.sora.irohawallet.design.Tone
import org.sora.irohawallet.design.WalletLanguage
import org.sora.irohawallet.design.WalletTheme
import org.sora.irohawallet.design.statusBand
import org.sora.irohawallet.design.generated.WalletColor
import org.sora.irohawallet.design.generated.WalletFeature
import org.sora.irohawallet.design.generated.WalletGradient
import org.sora.irohawallet.design.generated.WalletIcon
import org.sora.irohawallet.design.generated.WalletNavGroup
import org.sora.irohawallet.design.generated.WalletSpace
import org.sora.irohawallet.design.generated.WalletType
import org.sora.irohawallet.design.t

private val SIDEBAR_WIDTH = 232.dp
private val WIDE_WINDOW = 760.dp
private val CONTENT_WIDTH = 720.dp

/** What every screen gets: the wallet it shows and the ways to act on it. */
class Screen(
    val app: AppModel,
    val session: WalletSession,
    val wallet: SavedWallet,
    val actions: ActionModel,
    val connect: ConnectModel,
    val meetings: MeetingModel,
    val navigator: Navigator,
    val connection: Connection,
    val callPlace: CallPlace,
) {
    val service get() = app.service

    /** True when the app has this ability, the server is verified and it offers what is needed. */
    fun canWrite(ability: Ability): Boolean =
        ability in service.abilities && connection.status?.let { it.canWrite && ability in it.offered } == true

    /** One read that belongs to this wallet, network and [name]. */
    @Composable
    fun <T> load(name: String, read: suspend () -> T): LoadModel<T> =
        viewModel(key = "$name/${session.key}") { LoadModel(read = read) }
}

@Composable
fun WalletApp(app: AppModel, bip39: Bip39, options: LaunchOptions, reducedMotion: Boolean, onTheme: (Boolean) -> Unit) {
    val saved by app.saved.collectAsStateWithLifecycle()
    val connection by app.connection.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val systemTags = LocalConfiguration.current.locales.toLanguageTags().split(',')
    val language = WalletLanguage.forTag(saved.language) ?: WalletLanguage.preferred(systemTags)
    val copy = remember(language) {
        // Text shaping follows the app's language, so Japanese and Chinese get their own glyphs.
        LocaleList.setDefault(LocaleList(language.locale))
        Copy.parse(language, context.assets.open("copy/${language.tag}.json").bufferedReader().use { it.readText() })
    }
    val theme = ThemeChoice.entries.firstOrNull { it.name.equals(saved.theme, ignoreCase = true) } ?: ThemeChoice.System
    val direction = if (language.isRightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr
    WalletTheme(theme, copy, reducedMotion, onTheme) {
        CompositionLocalProvider(LocalLayoutDirection provides direction) {
            Box(Modifier.fillMaxSize().background(WalletColor.background.color)) {
                SakuraLayer(Modifier.fillMaxSize())
                val wallet = saved.active
                val session = wallet?.session(saved.server)
                val navigator = rememberNavigator(options.screen)
                if (session == null) {
                    WelcomeScreen(app, bip39, connection)
                } else {
                    val owner = session.key
                    val actions = viewModel(key = "actions/$owner") { ActionModel(app.service, session) }
                    // A pairing and a call go on while other screens are shown, but never into another wallet.
                    val connect = viewModel(key = "connect/$owner") { ConnectModel(app.service, session, app.isCurrent(session)) }
                    val meetings = viewModel(key = "meetings/$owner") {
                        val media = AppEnvironment.callMedia(context.applicationContext)
                        MeetingModel(app.service, session, actions, media, app.isCurrent(session))
                    }
                    val callPlace = remember(meetings) { CallPlace() }
                    Shell(Screen(app, session, wallet, actions, connect, meetings, navigator, connection, callPlace), bip39)
                }
            }
        }
    }
}

@Composable
private fun Shell(screen: Screen, bip39: Bip39) {
    val navigator = screen.navigator
    val step by screen.actions.step.collectAsStateWithLifecycle()
    val isActing = step != ActionStep.Idle
    val back = remember { Animatable(0f) }
    PredictiveBackHandler(enabled = isActing || navigator.canGoBack) { progress ->
        try {
            progress.collect { back.snapTo(it.progress) }
            if (isActing) screen.actions.dismiss() else navigator.back()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            back.snapTo(0f)
        }
    }
    val link by screen.app.link.collectAsStateWithLifecycle()
    LaunchedEffect(link) {
        // Only shows the screen. A review that is open stays in front of it.
        when (link?.kind) {
            WalletLink.Kind.Pairing -> navigator.open(WalletFeature.Connect)
            WalletLink.Kind.Meeting -> navigator.open(WalletFeature.Kaigi)
            null -> Unit
        }
    }
    val activity = LocalActivity.current
    LifecycleStartEffect(screen.meetings) {
        screen.meetings.setVisible(true)
        onStopOrDispose { if (activity?.isChangingConfigurations != true) screen.meetings.setVisible(false) }
    }
    val call by screen.meetings.media.view.collectAsStateWithLifecycle()
    call?.let { key(it) { CallPicture(it, screen.callPlace, Modifier.size(1.dp).alpha(0f), isCorner = true) } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val isWide = maxWidth >= WIDE_WINDOW
        Row(Modifier.fillMaxSize()) {
            if (isWide) Sidebar(screen, navigator)
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Box(
                    Modifier
                        .weight(1f)
                        .graphicsLayer {
                            val shrink = 1f - back.value * 0.06f
                            scaleX = shrink
                            scaleY = shrink
                            alpha = 1f - back.value * 0.3f
                        },
                ) {
                    val states = rememberSaveableStateHolder()
                    if (isActing) {
                        ActionPage(screen, step)
                    } else {
                        key(navigator.current.key) {
                            states.SaveableStateProvider(navigator.current.key) {
                                PlaceContent(screen, navigator.current, bip39, isWide)
                            }
                        }
                    }
                }
                // While somebody types, the page ends above the keyboard and shows the field.
                val keyboard = WindowInsets.ime
                val density = LocalDensity.current
                val isTyping by remember(keyboard, density) { derivedStateOf { keyboard.getBottom(density) > 0 } }
                if (!isWide && !isTyping) BottomBar(navigator, isEnabled = !isActing)
            }
        }
    }
}

/** Whether another app has opened a link for this screen. */
enum class LinkArrival { None, FilledIn, Unreadable }

/** Fills in a waiting link of [kind] with [onLink], once. A link that cannot be read leaves the field empty. */
@Composable
fun takeLink(screen: Screen, kind: WalletLink.Kind, onLink: (String) -> Unit): LinkArrival {
    val link by screen.app.link.collectAsStateWithLifecycle()
    var arrival by rememberSaveable { mutableStateOf(LinkArrival.None) }
    LaunchedEffect(link) {
        val waiting = link?.takeIf { it.kind == kind } ?: return@LaunchedEffect
        arrival = if (waiting.text == null) LinkArrival.Unreadable else LinkArrival.FilledIn
        onLink(waiting.text.orEmpty())
        screen.app.linkTaken()
    }
    return arrival
}

/** The scrolling page that every screen is drawn on. */
@Composable
fun Page(
    title: String,
    screen: Screen,
    subtitle: String? = null,
    isWide: Boolean = false,
    onBack: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBand(WindowInsets.statusBars, WalletColor.background.color)
            .windowInsetsPadding(WindowInsets.ime)
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier
                .widthIn(max = CONTENT_WIDTH)
                .fillMaxWidth()
                .padding(horizontal = WalletSpace.x4)
                .padding(top = WalletSpace.x2, bottom = WalletSpace.x5),
            verticalArrangement = Arrangement.spacedBy(WalletSpace.x4),
        ) {
            PageHeader(title, subtitle, screen, isWide, onBack)
            content()
        }
    }
}

@Composable
private fun PageHeader(title: String, subtitle: String?, screen: Screen, isWide: Boolean, onBack: (() -> Unit)?) {
    Column(verticalArrangement = Arrangement.spacedBy(WalletSpace.x1)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(WalletSpace.x1),
        ) {
            if (onBack != null) ToolButton(WalletIcon.Chevron, t("Back"), onBack, rotation = 180f)
            Column(Modifier.weight(1f)) {
                if (subtitle != null) HelperText(subtitle)
                Text(
                    title,
                    Modifier.semantics { heading() },
                    color = WalletColor.textStrong.color,
                    style = WalletType.title.text.copy(fontSize = WalletType.title.text.fontSize * 0.86f),
                )
            }
            if (!isWide) {
                val label = t(WalletFeature.Account.titleKey) + ": " + screen.wallet.name
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { screen.navigator.open(WalletFeature.Account) }
                        .semantics { contentDescription = label },
                    contentAlignment = Alignment.Center,
                ) { KamonCrest(screen.session.accountId, size = CrestSize.Medium) }
            }
        }
        NetworkLine(screen)
    }
}

/** Which network this is, whether it can be trusted, and whether the data is made up. */
@Composable
private fun NetworkLine(screen: Screen) {
    val connection = screen.connection
    val status = connection.status
    val color = when {
        connection.isChecking -> WalletColor.textMuted.color
        status?.canWrite == true -> WalletColor.success.color
        else -> WalletColor.warning.color
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WalletSpace.x2),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        HelperText(
            when {
                connection.isChecking -> t("Checking the network…")
                status?.canWrite == true -> screen.session.network.label
                status?.identity == EndpointIdentity.Matched -> screen.session.network.label + " · " + t("Read only")
                else -> screen.session.network.label + " · " + t("Sending paused")
            },
            Modifier.weight(1f),
        )
        if (screen.service.isSample) StatusBadge(t("Sample data"), tone = Tone.Warning)
    }
}

@Composable
private fun BottomBar(navigator: Navigator, isEnabled: Boolean) {
    val daily = listOf(WalletFeature.Wallet, WalletFeature.Send, WalletFeature.Receive).map(Place::Feature)
    Column(Modifier.fillMaxWidth().background(WalletColor.surface.color)) {
        RowDivider()
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .heightIn(min = 64.dp)
                .padding(horizontal = WalletSpace.x2, vertical = WalletSpace.x1)
                .selectableGroup(),
            horizontalArrangement = Arrangement.SpaceAround,
        ) {
            daily.forEach { place ->
                BarItem(
                    t(place.feature.navKey), place.feature.icon, navigator.current == place, isEnabled,
                    Modifier.weight(1f),
                ) { navigator.select(place) }
            }
            BarItem(t("More"), WalletIcon.Menu, navigator.current !in daily, isEnabled, Modifier.weight(1f)) {
                navigator.select(Place.More)
            }
        }
    }
}

@Composable
private fun BarItem(
    label: String,
    icon: WalletIcon,
    isSelected: Boolean,
    isEnabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .selectable(isSelected, enabled = isEnabled, role = Role.Tab, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        IconTile(icon, isSelected)
        Text(
            label,
            color = if (isSelected) WalletColor.accentStrong.color else WalletColor.textMuted.color,
            style = WalletType.label.text,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun IconTile(icon: WalletIcon, isSelected: Boolean) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .size(32.dp)
            .clip(shape)
            .then(if (isSelected) Modifier.background(WalletGradient.accent.brush) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        LineIcon(icon, if (isSelected) WalletColor.textOnAccent.color else WalletColor.textMuted.color, size = 20.dp)
    }
}

@Composable
private fun Sidebar(screen: Screen, navigator: Navigator) {
    Row(Modifier.width(SIDEBAR_WIDTH).fillMaxHeight().background(WalletColor.surface.color)) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .statusBand(WindowInsets.statusBars, WalletColor.surface.color)
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start))
                .padding(WalletSpace.x3)
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            AccountLine(
                screen.session.accountId,
                Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(role = Role.Button) { navigator.select(Place.Feature(WalletFeature.Account)) }
                    .padding(WalletSpace.x2),
                name = screen.wallet.name,
            )
            WalletNavGroup.entries.forEach { group ->
                LabelText(t(group.labelKey), Modifier.padding(start = WalletSpace.x2, top = WalletSpace.x3, bottom = WalletSpace.x1))
                group.features.forEach { SidebarItem(it, navigator) }
            }
            Spacer(Modifier.size(WalletSpace.x3))
            SidebarItem(WalletFeature.Connect, navigator)
            SidebarItem(WalletFeature.Settings, navigator)
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(WalletColor.border.color))
    }
}

@Composable
private fun SidebarItem(feature: WalletFeature, navigator: Navigator) {
    val place = Place.Feature(feature)
    val isSelected = navigator.current == place
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .then(
                if (isSelected) {
                    Modifier.background(SolidColor(WalletColor.accentSoft.color), alpha = SELECTED_TINT_ALPHA)
                        .border(1.dp, WalletColor.border.color, shape)
                } else {
                    Modifier
                },
            )
            .selectable(isSelected, role = Role.Tab) { navigator.select(place) }
            .heightIn(min = 48.dp)
            .padding(horizontal = WalletSpace.x2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WalletSpace.x2),
    ) {
        IconTile(feature.icon, isSelected)
        Text(
            t(feature.navKey),
            color = if (isSelected) WalletColor.accentStrong.color else WalletColor.text.color,
            style = WalletType.strong.text,
        )
    }
}

@Composable
private fun PlaceContent(screen: Screen, place: Place, bip39: Bip39, isWide: Boolean) {
    // A feature has the same names in every app. They come from design/features.json.
    val feature = (place as? Place.Feature)?.feature
    val title = if (feature == null) t("More") else t(feature.titleKey)
    val isTab = feature == null || feature in TABS
    val back = screen.navigator::back.takeIf { !isTab && !isWide }
    Page(title, screen, feature?.let { t(it.subtitleKey) }, isWide, back) {
        when (place) {
            Place.More -> MoreScreen(screen)
            is Place.Feature -> when (place.feature) {
                WalletFeature.Account -> AccountsScreen(screen, bip39)
                WalletFeature.Wallet -> WalletScreen(screen)
                WalletFeature.Activity -> ActivityScreen(screen)
                WalletFeature.Send -> SendScreen(screen)
                WalletFeature.Receive -> ReceiveScreen(screen)
                WalletFeature.Kaigi -> KaigiScreen(screen)
                WalletFeature.Staking -> StakingScreen(screen)
                WalletFeature.Subscriptions -> SubscriptionsScreen(screen)
                WalletFeature.Governance -> ParliamentScreen(screen)
                WalletFeature.Courts -> CourtsScreen(screen)
                WalletFeature.Stats -> StatsScreen(screen)
                WalletFeature.Soracloud -> CloudScreen(screen)
                WalletFeature.Vpn -> VpnScreen(screen)
                WalletFeature.Explore -> ExploreScreen(screen)
                WalletFeature.Sccp -> BridgeScreen(screen)
                WalletFeature.Offline -> OfflineScreen(screen)
                WalletFeature.Connect -> ConnectScreen(screen)
                WalletFeature.Settings -> SettingsScreen(screen)
            }
        }
    }
}

private val TABS = setOf(WalletFeature.Wallet, WalletFeature.Send, WalletFeature.Receive)
