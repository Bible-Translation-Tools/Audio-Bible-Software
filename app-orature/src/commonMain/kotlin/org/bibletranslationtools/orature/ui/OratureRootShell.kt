package org.bibletranslationtools.orature.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.SpaceDashboard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.home
import org.bibletranslationtools.orature.resources.info
import org.bibletranslationtools.orature.resources.projects
import org.bibletranslationtools.orature.resources.resources
import org.bibletranslationtools.orature.resources.settings
import org.bibletranslationtools.orature.ui.components.OratureInfoDrawer
import org.bibletranslationtools.orature.ui.components.OratureResourcesDrawer
import org.bibletranslationtools.orature.ui.components.OratureSettingsDrawer
import org.bibletranslationtools.orature.ui.components.isMobileLayout
import org.bibletranslationtools.orature.ui.navigation.OratureHomeRoute
import org.bibletranslationtools.orature.ui.navigation.OratureSplashRoute
import org.bibletranslationtools.shared.ui.platform.PlatformBackHandler
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/** Which drawer (if any) is currently open over the content. */
private enum class OpenDrawer { NONE, RESOURCES, SETTINGS, INFO }

/**
 * The persistent app shell: navigation plus the Resources/Settings/Info drawers, OUTSIDE the nav
 * graph, around [content] (the NavHost). Nothing is shown on the splash route.
 */
@Composable
fun OratureRootShell(
    navController: NavHostController,
    content: @Composable () -> Unit
) {
    // Locked while an external editor plugin has a take open (currently set by Final Review) — the
    // shell lives outside the nav graph entirely, so this app-scoped lock is how that reaches it.
    val navigationLock = koinInject<OratureNavigationLock>()
    val locked by navigationLock.locked.collectAsState()

    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val isHome = destination?.hasRoute(OratureHomeRoute::class) == true

    OratureShellLayout(
        isSplash = destination?.hasRoute(OratureSplashRoute::class) == true,
        isHome = isHome,
        locked = locked,
        onHome = {
            if (!isHome) {
                navController.navigate(OratureHomeRoute) {
                    popUpTo(OratureHomeRoute) { inclusive = false }
                    launchSingleTop = true
                }
            }
        },
        content = content
    )
}

/**
 * The shell's layout. The mobile layout gets the mobile design's bottom bar, on Home only. The
 * desktop layout gets the desktop design's rail on every screen: Home at the top; Resources,
 * Settings and Info at the bottom. The design names that item "Manage Source"; it is called
 * Resources in both layouts, and opens the Resources drawer (installed source texts and audio).
 *
 * The drawers overlay the content and are as wide as the window allows (up to 550dp), so on a
 * phone an open drawer reads as its own tab.
 */
@Composable
internal fun OratureShellLayout(
    isSplash: Boolean,
    isHome: Boolean,
    locked: Boolean,
    onHome: () -> Unit,
    content: @Composable () -> Unit
) {
    var openDrawer by remember { mutableStateOf(OpenDrawer.NONE) }
    val mobile = isMobileLayout()
    val showRail = !isSplash && !mobile
    val showBar = !isSplash && mobile && isHome

    fun toggle(drawer: OpenDrawer) {
        openDrawer = if (openDrawer == drawer) OpenDrawer.NONE else drawer
    }
    val goHome = {
        openDrawer = OpenDrawer.NONE
        onHome()
    }

    // On a phone an open drawer covers the whole content, so system back must close it.
    PlatformBackHandler(enabled = openDrawer != OpenDrawer.NONE) { openDrawer = OpenDrawer.NONE }

    Row(modifier = Modifier.fillMaxSize()) {
        if (showRail) {
            // Disabled (dimmed, inert) while locked — visible for context, same treatment as the
            // translation page's own steps drawer/chapter selector under the same lock.
            @Composable
            fun item(icon: ImageVector, label: StringResource, selected: Boolean, onClick: () -> Unit) = NavigationRailItem(
                selected = selected,
                onClick = onClick,
                icon = { Icon(icon, contentDescription = null) },
                label = { Text(stringResource(label), textAlign = TextAlign.Center) },
                enabled = !locked,
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = OratureColors.Primary,
                    selectedTextColor = OratureColors.Primary,
                    indicatorColor = OratureColors.PrimaryLight,
                    unselectedIconColor = OratureColors.RegularText80,
                    unselectedTextColor = OratureColors.RegularText80
                )
            )
            // 80dp as in the desktop design.
            NavigationRail(modifier = Modifier.width(80.dp), containerColor = MaterialTheme.colorScheme.surface) {
                item(Icons.Filled.Home, Res.string.home, isHome && openDrawer == OpenDrawer.NONE, goHome)
                Spacer(Modifier.weight(1f))
                item(Icons.Outlined.SpaceDashboard, Res.string.resources, openDrawer == OpenDrawer.RESOURCES) {
                    toggle(OpenDrawer.RESOURCES)
                }
                item(Icons.Filled.Settings, Res.string.settings, openDrawer == OpenDrawer.SETTINGS) {
                    toggle(OpenDrawer.SETTINGS)
                }
                item(Icons.Filled.Info, Res.string.info, openDrawer == OpenDrawer.INFO) { toggle(OpenDrawer.INFO) }
            }
        }
        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            // Content area (beside the rail / above the bar, or full-bleed); drawers overlay it. The
            // rail and bar pad themselves for the system bars, so the content doesn't again.
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .consumeWindowInsets(
                        when {
                            showRail -> NavigationRailDefaults.windowInsets.only(WindowInsetsSides.Start)
                            showBar -> NavigationBarDefaults.windowInsets.only(WindowInsetsSides.Bottom)
                            else -> WindowInsets(0, 0, 0, 0)
                        }
                    )
            ) {
                content()

                if (!isSplash && openDrawer != OpenDrawer.NONE) {
                    // Dimming scrim: click outside closes the drawer (JVM: HiddenSidesPane + dim overlay).
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.32f))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { openDrawer = OpenDrawer.NONE }
                    )
                    when (openDrawer) {
                        OpenDrawer.SETTINGS -> OratureSettingsDrawer(
                            onClose = { openDrawer = OpenDrawer.NONE },
                            modifier = Modifier.align(Alignment.CenterStart)
                        )
                        OpenDrawer.RESOURCES -> OratureResourcesDrawer(
                            onClose = { openDrawer = OpenDrawer.NONE },
                            modifier = Modifier.align(Alignment.CenterStart)
                        )
                        OpenDrawer.INFO -> OratureInfoDrawer(
                            onClose = { openDrawer = OpenDrawer.NONE },
                            modifier = Modifier.align(Alignment.CenterStart)
                        )
                        OpenDrawer.NONE -> Unit
                    }
                }
            }
            if (showBar) {
                val colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = OratureColors.Primary,
                    selectedTextColor = OratureColors.Primary,
                    indicatorColor = OratureColors.PrimaryLight,
                    unselectedIconColor = OratureColors.RegularText80,
                    unselectedTextColor = OratureColors.RegularText80
                )
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    @Composable
                    fun item(icon: ImageVector, label: StringResource, selected: Boolean, onClick: () -> Unit) =
                        NavigationBarItem(
                            selected = selected,
                            onClick = onClick,
                            icon = { Icon(icon, contentDescription = null) },
                            label = { Text(stringResource(label)) },
                            enabled = !locked,
                            colors = colors
                        )
                    item(Icons.Outlined.Folder, Res.string.projects, openDrawer == OpenDrawer.NONE, goHome)
                    // Installed source texts and source audio: sizes, what uses them, removing unused ones.
                    item(Icons.AutoMirrored.Filled.MenuBook, Res.string.resources, openDrawer == OpenDrawer.RESOURCES) {
                        toggle(OpenDrawer.RESOURCES)
                    }
                    item(Icons.Filled.Settings, Res.string.settings, openDrawer == OpenDrawer.SETTINGS) {
                        toggle(OpenDrawer.SETTINGS)
                    }
                    item(Icons.Outlined.Info, Res.string.info, openDrawer == OpenDrawer.INFO) { toggle(OpenDrawer.INFO) }
                }
            }
        }
    }
}
