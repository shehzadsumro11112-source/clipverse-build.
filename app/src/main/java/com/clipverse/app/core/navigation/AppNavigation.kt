package com.clipverse.app.core.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.push.AskNotificationPermission
import com.clipverse.app.core.push.PendingOpen
import com.clipverse.app.core.push.PushRegistrar
import com.clipverse.app.core.theme.CvColors
import kotlinx.coroutines.flow.first
import com.clipverse.app.core.util.VisitTracker
import com.clipverse.app.feature.admin.AdminScreen
import com.clipverse.app.core.ui.ComingSoonScreen
import com.clipverse.app.feature.auth.AuthScreen
import com.clipverse.app.feature.community.CommunityScreen
import com.clipverse.app.feature.editor.EditorUi
import com.clipverse.app.feature.home.HomeScreen
import com.clipverse.app.feature.join.JoinDoor
import com.clipverse.app.feature.join.JoinHost
import com.clipverse.app.feature.profile.ProfileScreen
import com.clipverse.app.feature.shorts.ShortsScreen
import com.clipverse.app.feature.upload.UploadScreen
import com.clipverse.app.feature.watch.MiniPlayerOverlay
import com.clipverse.app.feature.watch.WatchScreen
import androidx.compose.ui.unit.dp

/**
 * The single navigation graph of the app.
 * HOW LATER SLICES PLUG IN: replace the ComingSoonScreen of a route with the real screen. Nothing else changes.
 */
@Composable
fun AppNavigation() {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val onShorts = route == Routes.SHORTS
    // the full player and the full-screen Editor hide the bottom bar
    val playing = route == Routes.CATCH || route == Routes.ROOF || route == Routes.SHADOW      // their cameras need the whole screen
    val onWatch = route == Routes.WATCH || route == Routes.CHAT || route == Routes.WISH || route == Routes.STYLE || playing || ((route == Routes.UPLOAD || route == Routes.EDITOR) && EditorUi.fullScreen)

    // A video shared into ClipVerse (VEXORA "Post to ClipVerse", or another app): open the post screen
    val shared by com.clipverse.app.vexora.SharedVideo.uri.collectAsState()
    LaunchedEffect(shared) {
        if (shared != null) nav.navigate(Routes.UPLOAD) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
        }
    }

    // Studio finished a video and wants to post it: open the Editor's post screen
    val studioPost = com.clipverse.app.studio.StudioBridge.post
    LaunchedEffect(studioPost) {
        if (studioPost != null) nav.navigate(Routes.EDITOR) { launchSingleTop = true }
    }

    // Visitors list (Admin): record this visit, again after login. Push: save this phone's address for the logged-in person.
    val me by ServiceLocator.auth.user.collectAsState()
    LaunchedEffect(me?.uid) {
        VisitTracker.record(me?.uid)
        me?.uid?.let { PushRegistrar.register(it) }
        com.clipverse.app.core.pro.ProAccess.watch(me?.uid)
    }
    // The person's own document (name and photo), as the website makes it at the first login: others see the photo next to the videos.
    LaunchedEffect(me?.uid) {
        val uid = me?.uid ?: return@LaunchedEffect
        kotlinx.coroutines.delay(4000)                 // after "Sign up" the name is saved a moment later
        try { if (ServiceLocator.profiles.ensureProfile(uid)) com.clipverse.app.core.util.UserCache.forget(uid) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { /* tried again at the next start */ }
        com.clipverse.app.feature.join.Members.of(uid, mine = true)         // the own member number is written down once
    }
    // Messages: the list of chats is live while the app is in front
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(me?.uid, owner) { owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { com.clipverse.app.feature.chat.ChatHub.watch(me?.uid) } }
    // Asks people without an account when they want more than watching, does it right after joining, and says welcome.
    val goAuth = { nav.navigate(Routes.AUTH) { launchSingleTop = true } }
    JoinHost(onEmail = { new -> JoinDoor.signUp = new; goAuth() }, onMake = { nav.navigate(Routes.UPLOAD) { launchSingleTop = true } })
    AskNotificationPermission(loggedIn = me != null && !JoinDoor.welcoming && !com.clipverse.app.core.ads.AdConsent.open)
    // Who is in the app needs no note today; somebody without an account is asked once in a while, in ClipVerse's own words
    LaunchedEffect(owner) { owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { com.clipverse.app.core.push.DailyNote.opened(owner as? android.content.Context ?: ServiceLocator.appContext) } }
    com.clipverse.app.core.push.AskGuest(guest = me == null, free = JoinDoor.ask == null && !com.clipverse.app.core.ads.AdConsent.open && (route == Routes.SHORTS || route == Routes.HOME))

    // Logged out by Firebase itself (not by the user): say why, and offer to log in again.
    val forcedOut by ServiceLocator.auth.forcedOut.collectAsState()
    if (forcedOut) androidx.compose.material3.AlertDialog(
        onDismissRequest = { ServiceLocator.auth.clearForcedOut() },
        containerColor = CvColors.Surface,
        title = { androidx.compose.material3.Text("You were logged out", color = CvColors.TextPrimary) },
        text = { androidx.compose.material3.Text("This happens when your password was changed (for example with \"Forgot password?\") or your account was changed on another phone. Please log in again.", color = CvColors.TextSecondary) },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { ServiceLocator.auth.clearForcedOut(); JoinDoor.signUp = false; goAuth() }) { androidx.compose.material3.Text("Log in", color = CvColors.Pink) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { ServiceLocator.auth.clearForcedOut() }) { androidx.compose.material3.Text("Later", color = CvColors.TextSecondary) } }
    )

    // Left side bar (My Verse): one handler for the profile and the list pages.
    val railGo: (String) -> Unit = { key ->
        val target = when (key) {
            com.clipverse.app.feature.library.RailKey.EXPLORE -> Routes.HOME
            com.clipverse.app.feature.library.RailKey.EARN -> Routes.EARN
            com.clipverse.app.feature.library.RailKey.PRO -> Routes.PRO
            com.clipverse.app.feature.library.RailKey.LIVE -> Routes.LIVE
            else -> Routes.list(key)
        }
        if (nav.currentBackStackEntry?.destination?.route == Routes.LIST) nav.popBackStack()
        if (target == Routes.HOME) nav.popBackStack(Routes.HOME, false) else nav.navigate(target) { launchSingleTop = true }
    }

    // A tapped notification opens that video.
    val openVideo by PendingOpen.videoId.collectAsState()
    LaunchedEffect(openVideo) {
        val id = openVideo
        if (!id.isNullOrBlank()) {
            nav.currentBackStackEntryFlow.first()   // the app was just started by the link: wait until the first screen is there
            nav.navigate(Routes.watch(id)) { launchSingleTop = true }
            PendingOpen.videoId.value = null
        }
    }
    // A tapped profile link opens that person's page.
    val openUser by PendingOpen.userId.collectAsState()
    LaunchedEffect(openUser) {
        val uid = openUser
        if (!uid.isNullOrBlank()) {
            nav.currentBackStackEntryFlow.first()   // the app was just started by the link: wait until the first screen is there
            nav.navigate(Routes.user(uid)) { launchSingleTop = true }
            PendingOpen.userId.value = null
        }
    }

    // A tapped wish link opens the wish videos, with that design.
    val openWish by PendingOpen.wish.collectAsState()
    LaunchedEffect(openWish) {
        val d = openWish
        if (d != null) {
            nav.currentBackStackEntryFlow.first()
            nav.navigate(Routes.wish(d)) { launchSingleTop = true }
            PendingOpen.wish.value = null
        }
    }
    // Catch It and One Roof links
    val openCatch by PendingOpen.catchCode.collectAsState()
    LaunchedEffect(openCatch) { openCatch?.let { c -> nav.currentBackStackEntryFlow.first(); if (nav.currentDestination?.route == Routes.CATCH) nav.popBackStack(); nav.navigate(Routes.catchIt(c)); PendingOpen.catchCode.value = null } }
    val openRoof by PendingOpen.roofCode.collectAsState()
    LaunchedEffect(openRoof) { openRoof?.let { c -> nav.currentBackStackEntryFlow.first(); if (nav.currentDestination?.route == Routes.ROOF) nav.popBackStack(); nav.navigate(Routes.roof(c)); PendingOpen.roofCode.value = null } }
    val openShadow by PendingOpen.shadow.collectAsState()
    LaunchedEffect(openShadow) { if (openShadow) { nav.currentBackStackEntryFlow.first(); nav.navigate(Routes.SHADOW) { launchSingleTop = true }; PendingOpen.shadow.value = false } }
    // A tapped message notification opens that chat (somebody who is not logged in any more sees the inbox)
    val openChat by PendingOpen.chatWith.collectAsState()
    LaunchedEffect(openChat) { openChat?.let { c -> nav.currentBackStackEntryFlow.first(); if (nav.currentDestination?.route == Routes.CHAT) nav.popBackStack(); nav.navigate(if (ServiceLocator.auth.user.value != null) Routes.chat(c) else Routes.INBOX) { launchSingleTop = true }; PendingOpen.chatWith.value = null } }
    val goUser = { uid: String -> nav.navigate(Routes.user(uid)) { launchSingleTop = true } }
    val goWatch = { id: String -> nav.navigate(Routes.watch(id)) { launchSingleTop = true } }
    val goTag = { t: String -> nav.navigate(Routes.tag(t)) }
    val goSearch = { nav.navigate(Routes.SEARCH) { launchSingleTop = true } }
    val goInbox = { nav.navigate(Routes.INBOX) { launchSingleTop = true } }
    val goChat = { uid: String -> nav.navigate(Routes.chat(uid)) { launchSingleTop = true } }
    val goPeople = { uid: String, tab: String -> nav.navigate(Routes.people(uid, tab)) }
    val goUpload = { nav.navigate(Routes.UPLOAD) { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true } }
    val goWish = { nav.navigate(Routes.wish()) { launchSingleTop = true } }
    val goStyle = { nav.navigate(Routes.style()) { launchSingleTop = true } }
    // Glam Camera and Hide My Face live on the Upload page; the page opens the camera itself
    // cards on Home, in Edit and on the Upload page open these pages themselves
    LaunchedEffect(com.clipverse.app.feature.home.CreateDoor.route) { com.clipverse.app.feature.home.CreateDoor.route?.let { r -> com.clipverse.app.feature.home.CreateDoor.route = null; nav.currentBackStackEntryFlow.first(); nav.navigate(r) { launchSingleTop = true } } }
    val goCamera = { s: com.clipverse.app.feature.glam.GlamSheet -> com.clipverse.app.feature.glam.GlamDoor.open = s; nav.navigate(Routes.UPLOAD) { launchSingleTop = true } }

    Scaffold(
        containerColor = CvColors.Background,
        bottomBar = {
            if (!onWatch) ClipBottomBar(
                currentRoute = route,
                overVideo = onShorts,
                onNavigate = { target ->
                    nav.navigate(target) {
                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            )
        }
    ) { inner: PaddingValues ->
        // On Shorts the video goes under the bar; everywhere else the content sits above the bar.
        val contentModifier = if (onShorts) Modifier.fillMaxSize() else if (route == Routes.HOME || route == Routes.COMMUNITY || route == Routes.CHAT || route == Routes.SEARCH || route == Routes.PEOPLE || route == Routes.INBOX || route == Routes.TAG || route == Routes.WISH || route == Routes.STYLE || route == Routes.PHOTO || route == Routes.PHOTOFX) Modifier.fillMaxSize().padding(inner).consumeWindowInsets(inner) else if (playing) Modifier.fillMaxSize() else Modifier.fillMaxSize().padding(inner)
        Box(modifier = contentModifier) {
            NavHost(navController = nav, startDestination = Routes.SHORTS) {
                composable(Routes.HOME) {
                    HomeScreen(
                        onOpenVideo = { nav.navigate(Routes.watch(it)) { launchSingleTop = true } },
                        onOpenUser = { nav.navigate(Routes.user(it)) { launchSingleTop = true } },
                        onOpenUpload = { nav.navigate(Routes.UPLOAD) { launchSingleTop = true } },
                        onOpenSearch = goSearch, onInbox = goInbox,
                        onOpenProfile = { nav.navigate(Routes.PROFILE) { launchSingleTop = true } },
                        onLogin = goAuth,
                        onOpenSettings = { nav.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                        onWish = goWish, onStyle = goStyle, onCamera = goCamera
                    )
                }
                composable(
                    route = Routes.WISH,
                    arguments = listOf(navArgument("design") { type = NavType.StringType; defaultValue = "" })
                ) { entry ->
                    com.clipverse.app.feature.wish.WishScreen(
                        start = entry.arguments?.getString("design"),
                        onBack = { nav.popBackStack() },
                        // the finished video goes to the post screen, like a video shared from another app
                        onPost = { com.clipverse.app.vexora.SharedVideo.uri.value = it }
                    )
                }
                composable(
                    route = Routes.STYLE,
                    arguments = listOf(navArgument("kind") { type = NavType.StringType; defaultValue = "" })
                ) { entry ->
                    com.clipverse.app.feature.style.StyleScreen(
                        start = entry.arguments?.getString("kind"),
                        onBack = { nav.popBackStack() },
                        onPost = { com.clipverse.app.vexora.SharedVideo.uri.value = it }
                    )
                }
                composable(Routes.PHOTO) {
                    com.clipverse.app.feature.photo.PhotoLabScreen(
                        onBack = { nav.popBackStack() },
                        onCamera = { f -> com.clipverse.app.feature.glam.GlamDoor.photo = true; com.clipverse.app.feature.glam.GlamDoor.filter = f; nav.popBackStack(); nav.navigate(Routes.UPLOAD) { launchSingleTop = true } },
                        onVideo = { nav.navigate(Routes.PHOTOFX) { launchSingleTop = true } }
                    )
                }
                composable(Routes.CATCH, arguments = listOf(navArgument("code") { type = NavType.StringType; defaultValue = "" })) { entry ->
                    com.clipverse.app.feature.play.CatchScreen(start = entry.arguments?.getString("code"), onBack = { nav.popBackStack() }, onPost = { com.clipverse.app.vexora.SharedVideo.uri.value = it })
                }
                composable(Routes.ROOF, arguments = listOf(navArgument("code") { type = NavType.StringType; defaultValue = "" })) { entry ->
                    com.clipverse.app.feature.play.RoofScreen(start = entry.arguments?.getString("code"), onBack = { nav.popBackStack() }, onPost = { com.clipverse.app.vexora.SharedVideo.uri.value = it })
                }
                composable(Routes.SHADOW) { com.clipverse.app.feature.play.ShadowScreen(onBack = { nav.popBackStack() }, onPost = { com.clipverse.app.vexora.SharedVideo.uri.value = it }) }
                composable(Routes.PHOTOFX) {
                    com.clipverse.app.feature.photofx.PhotoFxScreen(
                        onBack = { nav.popBackStack() },
                        onPost = { com.clipverse.app.vexora.SharedVideo.uri.value = it }
                    )
                }
                composable(
                    route = Routes.WATCH,
                    arguments = listOf(navArgument("id") { type = NavType.StringType })
                ) { entry ->
                    WatchScreen(
                        id = entry.arguments?.getString("id").orEmpty(),
                        onBack = { nav.popBackStack() },
                        onOpenVideo = { nav.navigate(Routes.watch(it)) },
                        onOpenUser = goUser, onTag = goTag, onOpenUpload = goUpload
                    )
                }
                composable(Routes.SHORTS) {
                    ShortsScreen(onWish = goWish, onOpenUser = goUser, onOpenUpload = goUpload, onSearch = goSearch, onInbox = goInbox, onTag = goTag)
                }
                composable(Routes.UPLOAD) {
                    UploadScreen(
                        editorMode = false,
                        onStyle = goStyle,
                        onOpenEditor = { nav.navigate(Routes.EDITOR) { launchSingleTop = true } },
                        onOpenShorts = {
                            nav.navigate(Routes.SHORTS) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        onOpenHome = {
                            nav.navigate(Routes.HOME) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    )
                }
                composable(Routes.EDITOR) {
                    UploadScreen(
                        editorMode = true,
                        onOpenShorts = {
                            nav.navigate(Routes.SHORTS) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        onOpenHome = {
                            nav.navigate(Routes.HOME) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    )
                }
                composable(Routes.COMMUNITY) {
                    CommunityScreen(
                        onOpenUser = { nav.navigate(Routes.user(it)) { launchSingleTop = true } }
                    )
                }
                composable(Routes.SEARCH) { com.clipverse.app.feature.search.SearchScreen(onBack = { nav.popBackStack() }, onOpenUser = goUser, onOpenWatch = goWatch, onTag = goTag, onOpenUpload = goUpload) }
                composable(Routes.TAG, arguments = listOf(navArgument("tag") { type = NavType.StringType })) { entry ->
                    com.clipverse.app.feature.search.TagScreen(entry.arguments?.getString("tag").orEmpty(), onBack = { nav.popBackStack() }, onOpenUser = goUser, onOpenWatch = goWatch, onTag = goTag, onOpenUpload = goUpload)
                }
                composable(Routes.PEOPLE, arguments = listOf(navArgument("uid") { type = NavType.StringType }, navArgument("tab") { type = NavType.StringType; defaultValue = "followers" })) { entry ->
                    com.clipverse.app.feature.people.PeopleScreen(entry.arguments?.getString("uid").orEmpty(), entry.arguments?.getString("tab").orEmpty(), onBack = { nav.popBackStack() }, onOpenUser = goUser)
                }
                composable(Routes.INBOX) { com.clipverse.app.feature.chat.InboxScreen(onBack = { nav.popBackStack() }, onOpenChat = goChat) }
                composable(Routes.CHAT, arguments = listOf(navArgument("uid") { type = NavType.StringType })) { entry ->
                    com.clipverse.app.feature.chat.ChatScreen(entry.arguments?.getString("uid").orEmpty(), onBack = { nav.popBackStack() }, onOpenUser = goUser, onOpenWatch = goWatch)
                }
                composable(Routes.PROFILE) {
                    ProfileScreen(
                        onLogin = goAuth,
                        onOpenWatch = { nav.navigate(Routes.watch(it)) { launchSingleTop = true } },
                        onOpenAdmin = { nav.navigate(Routes.ADMIN) { launchSingleTop = true } },
                        onRail = railGo,
                        onOpenSettings = { nav.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                        onOpenUser = goUser, onInbox = goInbox, onPeople = goPeople, onTag = goTag, onOpenUpload = goUpload
                    )
                }
                composable(
                    Routes.LIST,
                    arguments = listOf(androidx.navigation.navArgument("kind") { type = androidx.navigation.NavType.StringType })
                ) { entry ->
                    com.clipverse.app.feature.library.ListScreen(
                        kind = entry.arguments?.getString("kind").orEmpty(),
                        onSelect = railGo,
                        onOpenWatch = goWatch, onOpenUser = goUser, onTag = goTag, onOpenUpload = goUpload
                    )
                }
                composable(Routes.EARN) { com.clipverse.app.feature.library.EarningsScreen(onBack = { nav.popBackStack() }) }
                composable(Routes.PRO) {
                    com.clipverse.app.feature.pro.ProHubScreen(
                        onBack = { nav.popBackStack() },
                        onNewVideo = { nav.navigate(Routes.EDITOR) { launchSingleTop = true } },
                        onMyWorld = { nav.navigate(Routes.SHORTS) { launchSingleTop = true } },
                        onLive = { nav.navigate(Routes.LIVE) { launchSingleTop = true } },
                        onWish = goWish, onStyle = goStyle, onCamera = goCamera,
                        onOpenProject = { id ->
                            com.clipverse.app.feature.proeditor.OpenProject.id = id
                            nav.navigate(Routes.EDITOR) { launchSingleTop = true }
                        }
                    )
                }
                composable(Routes.LIVE) { com.clipverse.app.feature.library.LiveScreen(onBack = { nav.popBackStack() }) }
                composable(Routes.ADMIN) {
                    AdminScreen(onBack = { nav.popBackStack() }, onOpenVideo = goWatch)
                }
                composable(Routes.NOTIFICATIONS) {
                    ComingSoonScreen("Notifications", "Your notifications are available on the ClipVerse website.")
                }
                composable(Routes.SETTINGS) {
                    com.clipverse.app.feature.settings.SettingsScreen(
                        onBack = { nav.popBackStack() },
                        onOpenProfile = { nav.navigate(Routes.PROFILE) { launchSingleTop = true } },
                        onLogin = goAuth
                    )
                }
                composable(
                    route = Routes.USER,
                    arguments = listOf(navArgument("uid") { type = NavType.StringType })
                ) { entry ->
                    ProfileScreen(
                        uid = entry.arguments?.getString("uid"),
                        onLogin = goAuth,
                        onBack = { nav.popBackStack() },
                        onOpenWatch = { nav.navigate(Routes.watch(it)) { launchSingleTop = true } },
                        onOpenUser = { nav.navigate(Routes.user(it)) },
                        onChat = goChat, onPeople = goPeople, onTag = goTag, onOpenUpload = goUpload
                    )
                }
                composable(Routes.AUTH) {
                    AuthScreen(onDone = { nav.popBackStack() })
                }
            }

            // "Save video" goes on while the person looks at something else
            com.clipverse.app.feature.shorts.SavePill(Modifier.align(androidx.compose.ui.Alignment.TopCenter))

            // long-video mini player (after dragging the player down)
            MiniPlayerOverlay(
                onWatchScreen = route == Routes.WATCH,
                suspended = playing || route == Routes.SHORTS || route == Routes.WISH || route == Routes.STYLE || route == Routes.UPLOAD || route == Routes.EDITOR || route == Routes.AUTH,
                bottomPadding = if (onShorts) 72.dp else 0.dp,
                onOpen = { nav.navigate(Routes.watch(it)) { launchSingleTop = true } }
            )
        }
    }
}
