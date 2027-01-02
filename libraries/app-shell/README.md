# App shell

Artifact: `com.stillswarm.base:foundation-app-shell:0.1.3`.

`StillswarmAppShell` provides the Material scaffold and shared snackbar host.
`NavigationHandler` binds one Activity-scoped `NavigationCoordinator` to an
app-owned `NavHostController`, executing requests only while RESUMED.

Install the handler once beside your `NavHost`, outside individual destinations.
The app registers typed routes and chooses its start destination and transitions.
The handler does not construct the graph, own business state, or process intents.
Navigation Compose is exposed as an API dependency for apps building their graphs.
See the navigation module README and demo app for the complete wiring.

## Bottom bar

`StillswarmAppShell` accepts a `bottomBar` slot. `AppBottomBar` (from `:libraries:ui`) takes the
item list and the selected index; the shell supplies no navigation logic. Compute the active tab
with `rememberActiveTabIndex(navController, tabs)`: it tracks the last visited tab root, so
entries pushed inside a tab stay highlighted for that tab. After process death, a restored
mid-tab entry keeps the default index until a tab root is reached again.

```kotlin
val activeTab = rememberActiveTabIndex(navController = navController, tabs = tabs)
StillswarmAppShell(
    bottomBar = {
        AppBottomBar(
            items = tabs.mapIndexed { index, tab ->
                AppBottomBarItem(
                    label = tab.label,
                    onClick = {
                        coordinator.switchTab(
                            tab = tab,
                            popToRootOnReselect = activeTab == index,
                        )
                    },
                    icon = { Icon(imageVector = tab.icon, contentDescription = null) },
                )
            },
            selectedIndex = activeTab,
        )
    },
    content = content,
)
```

Tab roots register the bar themselves (one `StillswarmAppShell` per top-level screen); pushed
destinations stay full-bleed. `SettingsScreen` accepts the same optional `bottomBar` so shared
pages can act as tab roots.

Deep-link requests rebuild root + target synchronously in the root handler. URI parsing and intent dispatch live in navigation; the app owns allowed routes and Activity wiring.

## Shared pages

`SettingsScreen` and `AboutScreen` provide scrollable pages with a top-bar Back
button. Both enforce `StillswarmBaseTheme`, preserving the selected light/dark
mode while ignoring app colour overrides. Titles and Back descriptions can be
localized by callers; default English labels are Android resources.

Settings accepts a `LazyListScope` so apps can add sections and arbitrary content.
Use `SettingsSection`, `SettingsActionRow`, and `SettingsSwitchRow` for consistent
rows. The whole switch row is one accessible toggle target. Values, enabled
states, persistence, navigation, and errors belong to the app's ViewModel.

```kotlin
SettingsScreen(
    onBack = navigator::back,
    content = {
        item {
            SettingsSection(
                title = "Appearance",
                content = {
                    SettingsSwitchRow(
                        title = "Dark theme",
                        checked = state.dark,
                        onCheckedChange = model::setDark,
                    )
                },
            )
        }
    },
)
```

`AboutScreen` takes app name, a formatted version label, description, and Back
callback. Its optional icon, list of `AboutAction`s, and composable footer are
omitted when absent. Apps supply real support/privacy/store actions; the library
does not open links or infer destinations. No extra storage or Firebase dependency
is required. In the demo gallery, open the top-right menu → Settings or About.

## Feedback
Wrap the app root with `FeedbackHost(session = ...)` (from `:libraries:feedback`). `SettingsScreen`/`AboutScreen` then show a
"Send feedback" row automatically; pass `showFeedbackAction = false` to hide it, or `onSendFeedback` to supply your own handler.
Without a host or callback the row is omitted. `NavigationHandler(coordinator, navController, onRouteChanged)` reports the sanitised route for diagnostics.

## Growth (In-App Review & Update Gate)
Install `GrowthHost(updateGateSession, reviewSession, reviewLauncher, storeListingOpener)` inside
`FeedbackHost` around the `NavHost`. It enforces priority order (Force/Soft Update dialog blocks
review and feedback nudges until `UpToDate` and `RESUMED`), shows a throttled error snackbar wired
to `LocalFeedbackController`, and provides `LocalStoreListingOpener` so `SettingsScreen` and
`AboutScreen` show a *"Rate on Google Play"* row automatically (`showRateAppAction = false` to hide).
Pass `onFeedbackOpened = { scope.launch { reviewSession.recordFeedbackOpened() } }` to `FeedbackHost`
so opening the feedback sheet suppresses upcoming In-App Review prompts.

### Bug screenshot picker

Only Bug offers a system image picker when the relay advertises support. Source PNG, JPEG and WebP files are bounded at 12 MiB. Preview and remove before sending. Android re-encodes the selected image to a JPEG up to 2,048 pixels per side and 1 MiB. The host closes after text acceptance, attempts one upload and reports its outcome. Offline submissions queue text only. Changing category or leaving the form discards the screenshot. Diagnostic details are expandable.

Provide `LocalShellAnalytics` with the app's analytics instance for explicit shared interactions. The default is a no-op. `ShellImpression` records a presentation on composition entry. `shellClick` records an accepted action. Only predefined IDs are allowed. Screen tracking stays in navigation.
