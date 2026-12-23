package com.stillswarm.starter.ui.about

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.stillswarm.base.shell.pages.AboutScreen
import com.stillswarm.starter.BuildConfig
import com.stillswarm.starter.R

@Composable
fun StarterAboutScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AboutScreen(
        appName = stringResource(R.string.app_name),
        versionLabel = stringResource(
            R.string.about_version_label,
            BuildConfig.VERSION_NAME,
            BuildConfig.VERSION_CODE,
        ),
        description = stringResource(R.string.about_description),
        onBack = onBack,
        modifier = modifier,
    )
}
