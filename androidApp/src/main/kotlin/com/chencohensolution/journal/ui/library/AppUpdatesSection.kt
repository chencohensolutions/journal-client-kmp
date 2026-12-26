package com.chencohensolution.journal.ui.library

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chencohensolution.journal.R
import com.chencohensolution.journal.update.AppRelease
import com.chencohensolution.journal.update.UpdateState

/** Settings › App updates: how the update stands, the switch, and what the section does. */
internal class AppUpdatesUi(
    val state: UpdateState,
    val automatic: Boolean,
    /** Android lets Journal install apps, so an update found installs by itself with [automatic] on. */
    val canInstall: Boolean = true,
    val check: () -> Unit = {},
    val update: (AppRelease) -> Unit = {},
    val setAutomatic: (Boolean) -> Unit = {},
)

/** App updates: one row that says how the update stands and does what comes next on a tap, and the automatic switch. */
@Composable
internal fun AppUpdatesSection(updates: AppUpdatesUi) {
    SectionTitle(stringResource(R.string.update_title))
    SettingsCard {
        when (val state = updates.state) {
            is UpdateState.Latest -> UpdateRow(stringResource(R.string.update_latest), checkedLine(state.checkedAt), updates.check)
            UpdateState.Checking -> UpdateRow(stringResource(R.string.update_checking), null, null)
            is UpdateState.Available -> UpdateRow(
                stringResource(R.string.update_available, state.release.version),
                stringResource(if (updates.automatic && updates.canInstall) R.string.update_tap_or_wait else R.string.update_tap),
            ) { updates.update(state.release) }
            is UpdateState.Downloading -> UpdateRow(stringResource(R.string.update_downloading, state.release.version, state.percent), null, null)
            is UpdateState.Installing -> UpdateRow(stringResource(R.string.update_installing, state.release.version), null, null)
            is UpdateState.NeedsPermission -> UpdateRow(
                stringResource(R.string.update_permission),
                stringResource(R.string.update_permission_body),
            ) { updates.update(state.release) }
            is UpdateState.Failed -> UpdateRow(
                stringResource(R.string.update_failed, state.message),
                stringResource(R.string.update_tap_again),
            ) { state.release?.let(updates.update) ?: updates.check() }
        }
        RowDivider()
        SwitchRow(
            title = stringResource(R.string.update_automatic),
            body = stringResource(R.string.update_automatic_body),
            checked = updates.automatic,
            onChange = updates.setAutomatic,
        )
    }
}

@Composable
private fun checkedLine(checkedAt: Long): String {
    if (checkedAt == 0L) return stringResource(R.string.update_tap_check)
    val time = DateUtils.formatDateTime(LocalContext.current, checkedAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH)
    return stringResource(R.string.update_checked, time)
}

@Composable
private fun UpdateRow(title: String, body: String?, onClick: (() -> Unit)?) {
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(title, color = LibraryColors.OnBackground, style = LibraryType.RowTitle, fontWeight = FontWeight.SemiBold)
        if (body != null) Text(body, color = LibraryColors.Muted, style = LibraryType.Caption)
    }
}
