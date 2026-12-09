package org.bibletranslationtools.orature.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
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
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.info
import org.bibletranslationtools.orature.resources.projects
import org.bibletranslationtools.orature.resources.resources
import org.bibletranslationtools.orature.resources.settings
import org.bibletranslationtools.orature.ui.components.OratureInfoDrawer
import org.bibletranslationtools.orature.ui.components.OratureResourcesDrawer
import org.bibletranslationtools.orature.ui.components.OratureSettingsDrawer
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
 * graph, around [content] (the NavHost).
 *
 * Navigation follows the window width. Compact (phone) windows get a bottom bar, shown on Home
 * only as in the mobile design; wider windows get a rail on every screen, as the desktop app
 * always had. The drawers overlay the content and are as wide as the window allows (up to
 * 550dp), so on a phone an open drawer reads as its own tab.
 *
 * Nothing is shown on the splash route (a full-bleed loading screen).
 */
@Composable
fun OratureRootShell(
    navController: NavHostController,
    content: @Composable () -> Unit
) {
    var openDrawer by remember { mutableStateOf(OpenDrawer.NONE) }

    // Locked while an external editor plugin has a take open (currently set by Final Review) — the
    // shell lives outside the nav graph entirely, so this app-scoped lock is how that reaches it.
    val navigationLock = koinInject<OratureNavigationLock>()
    val locked by navigationLock.locked.collectAsState()

    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val isSplash = destination?.hasRoute(OratureSplashRoute::class) == true
    val isHome = destination?.hasRoute(OratureHomeRoute::class) == true

    val compact = NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfo()) ==
        NavigationSuiteType.NavigationBar
    val layoutType = when {
        isSplash -> NavigationSuiteType.None
        !compact -> NavigationSuiteType.NavigationRail
        isHome -> NavigationSuiteType.NavigationBar
        else -> NavigationSuiteType.None
    }

    fun toggle(drawer: OpenDrawer) {
        openDrawer = if (openDrawer == drawer) OpenDrawer.NONE else drawer
    }

    // On a phone an open drawer covers the whole content, so system back must close it.
    PlatformBackHandler(enabled = openDrawer != OpenDrawer.NONE) { openDrawer = OpenDrawer.NONE }

    val itemColors = NavigationSuiteDefaults.itemColors(
        navigationBarItemColors = NavigationBarItemDefaults.colors(
            selectedIconColor = OratureColors.Primary,
            selectedTextColor = OratureColors.Primary,
            indicatorColor = OratureColors.PrimaryLight,
            unselectedIconColor = OratureColors.RegularText80,
            unselectedTextColor = OratureColors.RegularText80
        ),
        navigationRailItemColors = NavigationRailItemDefaults.colors(
            selectedIconColor = OratureColors.Primary,
            selectedTextColor = OratureColors.Primary,
            indicatorColor = OratureColors.PrimaryLight,
            unselectedIconColor = OratureColors.RegularText80,
            unselectedTextColor = OratureColors.RegularText80
        )
    )

    NavigationSuiteScaffold(
        layoutType = layoutType,
        navigationSuiteColors = NavigationSuiteDefaults.colors(
            navigationBarContainerColor = MaterialTheme.colorScheme.surface,
            navigationRailContainerColor = MaterialTheme.colorScheme.surface
        ),
        containerColor = Color.Transparent,
        navigationSuiteItems = {
            // Disabled (dimmed, inert) while locked — visible for context, same treatment as the
            // translation page's own steps drawer/chapter selector under the same lock.
            fun destination(icon: ImageVector, label: StringResource, selected: Boolean, onClick: () -> Unit) = item(
                selected = selected,
                onClick = onClick,
                icon = { Icon(icon, contentDescription = null) },
                label = { Text(stringResource(label)) },
                enabled = !locked,
                colors = itemColors
            )
            destination(Icons.Outlined.Folder, Res.string.projects, isHome && openDrawer == OpenDrawer.NONE) {
                openDrawer = OpenDrawer.NONE
                if (!isHome) {
                    navController.navigate(OratureHomeRoute) {
                        popUpTo(OratureHomeRoute) { inclusive = false }
                        launchSingleTop = true
                    }
                }
            }
            // Installed source texts and source audio: sizes, what uses them, removing unused ones.
            destination(
                Icons.AutoMirrored.Filled.MenuBook, Res.string.resources, openDrawer == OpenDrawer.RESOURCES
            ) { toggle(OpenDrawer.RESOURCES) }
            destination(Icons.Filled.Settings, Res.string.settings, openDrawer == OpenDrawer.SETTINGS) {
                toggle(OpenDrawer.SETTINGS)
            }
            destination(Icons.Outlined.Info, Res.string.info, openDrawer == OpenDrawer.INFO) {
                toggle(OpenDrawer.INFO)
            }
        }
    ) {
        // Content area (beside the rail / above the bar, or full-bleed); drawers overlay it.
        Box(modifier = Modifier.fillMaxSize()) {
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
    }
}
