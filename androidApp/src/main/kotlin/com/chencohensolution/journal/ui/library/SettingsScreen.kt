package com.chencohensolution.journal.ui.library

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import com.chencohensolution.journal.R
import com.chencohensolution.journal.settings.KindsStatus
import com.chencohensolution.journal.settings.GroupingMode
import com.chencohensolution.journal.settings.PrivateMedia
import com.chencohensolution.journal.settings.SettingsState
import com.chencohensolution.journal.settings.SimilarityThreshold
import com.chencohensolution.journal.settings.TimelineGrouping
import androidx.compose.material3.LinearProgressIndicator
import com.chencohensolution.journal.server.CamerasState
import com.chencohensolution.journal.server.SoundFolderMark
import com.chencohensolution.journal.server.SoundFoldersState
import com.chencohensolution.journal.server.ServerIndexingState
import com.chencohensolution.journal.server.SyncProgress
import java.text.NumberFormat

internal class SettingsActions(
    val setGroupingMode: (GroupingMode) -> Unit = {},
    val setGapHours: (Int) -> Unit = {},
    val setSimilarityPercent: (Int) -> Unit = {},
    val resetSimilarity: () -> Unit = {},
    /** Opens Hidden and private (behind the phone's lock). */
    val openHidden: () -> Unit = {},
    /** Opens Settings › Your cameras. */
    val openCameras: () -> Unit = {},
    /** Opens Settings › Sound folders. */
    val openSoundFolders: () -> Unit = {},
    val setShowOnPhoneBadge: (Boolean) -> Unit = {},
    /** "Share JPEG XL as JPEG". */
    val setShareJpegXlAsJpeg: (Boolean) -> Unit = {},
    /** Opens Settings › Search. */
    val openSearch: () -> Unit = {},
    /** Opens Settings › Models on this phone. */
    val openModels: () -> Unit = {},
    /** Opens one of Settings' pages (Show in the app, Moments, Storage on this phone). */
    val openPage: (SettingsPage) -> Unit = {},
    /** Opens Settings › Backup. */
    val openBackup: () -> Unit = {},
    /** Settings › Moments: "Say what's hidden". */
    val setSayWhatsHidden: (Boolean) -> Unit = {},
    /** "Filter bar in Moments". */
    val setShowFilterBar: (Boolean) -> Unit = {},
    /** Settings › Loading Moments: rows read at a time, how near the end the next are read, and both back to the defaults. */
    val setMomentsRowsPerPage: (Int) -> Unit = {},
    val setMomentsLoadAhead: (Int) -> Unit = {},
    /** The viewer's photos made ready ahead, on each side. */
    val setViewerAhead: (Int) -> Unit = {},
    val resetMomentsPaging: () -> Unit = {},
    /** Reads the server's address and id again (they change while the app runs). */
    val refreshServer: () -> Unit = {},
    val back: () -> Unit = {},
)

/** Settings' first page, and the pages its rows open. Backup, Free up space, Hidden and private and Search are screens of their own. */
internal enum class SettingsPage { MAIN, SHOWN, MOMENTS, STORAGE, LOADING_MOMENTS }

/**
 * The user's choices, kept on this device: on [SettingsPage.MAIN] a short page of groups (Library, Privacy, Backup and
 * storage, Search), each row saying how it stands and opening a page of its own; the switches used most stay there.
 * See docs/screens/settings.md.
 */
@Composable
internal fun SettingsScreen(
    settings: SettingsState,
    actions: SettingsActions,
    page: SettingsPage = SettingsPage.MAIN,
    /** Show in the app's kinds with their totals and what isn't backed up, for its page and its row. */
    kinds: KindsStatus = KindsStatus(emptyList(), emptyList(), null),
    backup: BackupUi? = null,
    backupActions: BackupActions = BackupActions(),
    storage: StorageUi? = null,
    storageActions: StorageActions = StorageActions(),
    /** How far the library's sync is, shown on Hidden and private' row (after a change there); null when not syncing. */
    syncProgress: SyncProgress? = null,
    /** Search › On this phone, when the server lets phones keep its indexes; null: none. For Search's row. */
    phoneSearch: com.chencohensolution.journal.local.PhoneSearchState? = null,
    /** Search › On your server, when the server offers it; null: none. For Search's row. */
    indexing: ServerIndexingState? = null,
    /** Your cameras' last list, for its row; null when the server doesn't keep cameras (no row). */
    cameras: CamerasState? = null,
    /** Sound folders' last list, for its row; null when the server doesn't keep sound folders (no row). */
    soundFolders: SoundFoldersState? = null,
    /** Models on this phone, for its row under Search; null or none listed: no row. */
    models: com.chencohensolution.journal.local.PhoneModelsState? = null,
    /** App updates; null when this build doesn't update itself (no section). */
    updates: AppUpdatesUi? = null,
) {
    val title = when (page) {
        SettingsPage.MAIN -> R.string.library_settings
        SettingsPage.SHOWN -> R.string.settings_shown_title
        SettingsPage.MOMENTS -> R.string.settings_moments_title
        SettingsPage.STORAGE -> R.string.settings_storage_title
        SettingsPage.LOADING_MOMENTS -> R.string.settings_loading_title
    }

    SettingsScaffold(stringResource(title), actions.back) {
        when (page) {
            SettingsPage.MAIN -> MainPage(settings, actions, kinds, backup, storage, storageActions, syncProgress, phoneSearch, indexing, cameras, soundFolders, models, updates)
            SettingsPage.SHOWN -> ShowInAppPage(kinds, actions.openBackup, actions.openHidden)
            SettingsPage.MOMENTS -> MomentsPage(settings, actions)
            SettingsPage.STORAGE -> if (storage != null) StorageSection(storage, storageActions)
            SettingsPage.LOADING_MOMENTS -> LoadingMomentsPage(settings.momentsPaging, actions)
        }
    }
}

/** The groups, each row with its line. Backup and storage only when the app has them. */
@Composable
private fun MainPage(
    settings: SettingsState,
    actions: SettingsActions,
    kinds: KindsStatus,
    backup: BackupUi?,
    storage: StorageUi?,
    storageActions: StorageActions,
    syncProgress: SyncProgress?,
    phoneSearch: com.chencohensolution.journal.local.PhoneSearchState?,
    indexing: ServerIndexingState?,
    cameras: CamerasState?,
    soundFolders: SoundFoldersState?,
    models: com.chencohensolution.journal.local.PhoneModelsState?,
    updates: AppUpdatesUi?,
) {
    SectionTitle(stringResource(R.string.settings_library_title))
    Card {
        PageRow(stringResource(R.string.settings_shown_title), showInAppSummary(kinds)) { actions.openPage(SettingsPage.SHOWN) }
        RowDivider()
        if (cameras != null) {
            PageRow(stringResource(R.string.cameras_title), camerasSummary(cameras), actions.openCameras)
            RowDivider()
        }
        if (soundFolders != null) {
            PageRow(stringResource(R.string.sound_folders_title), soundFoldersSummary(soundFolders), actions.openSoundFolders)
            RowDivider()
        }
        PageRow(stringResource(R.string.settings_moments_title), momentsSummary(settings)) { actions.openPage(SettingsPage.MOMENTS) }
    }
    // Every group has a heading (the UX review, Nov 16, 2026): the switches about how photos show and are shared have their own.
    SectionTitle(stringResource(R.string.settings_display_title))
    Card {
        SwitchRow(
            title = stringResource(R.string.settings_on_phone_badge),
            body = stringResource(R.string.settings_on_phone_badge_body),
            checked = settings.showOnPhoneBadge,
            onChange = actions.setShowOnPhoneBadge,
        )
        RowDivider()
        SwitchRow(
            title = stringResource(R.string.settings_share_jxl_as_jpeg),
            body = stringResource(R.string.settings_share_jxl_as_jpeg_body),
            checked = settings.shareJpegXlAsJpeg,
            onChange = actions.setShareJpegXlAsJpeg,
        )
    }
    SectionTitle(stringResource(R.string.settings_privacy_title))
    // Show private media is in Hidden and private, behind the phone's lock (asked Oct 25, 2026).
    Card { HiddenRow(syncProgress, actions.openHidden) }
    if (backup != null || storage != null) {
        SectionTitle(stringResource(R.string.settings_backup_storage_title))
        Card {
            if (backup != null) PageRow(stringResource(R.string.settings_backup_title), backupStatus(backup), actions.openBackup)
            if (storage != null) {
                if (backup != null) RowDivider()
                PageRow(stringResource(R.string.settings_storage_title), storageSummary(storage)) { actions.openPage(SettingsPage.STORAGE) }
                RowDivider()
                PageRow(stringResource(R.string.settings_free_up_title), freeUpRowText(storage.freeUp), storageActions.openFreeUp)
            }
        }
    }
    SectionTitle(stringResource(R.string.settings_search_title))
    Card {
        SearchSettingsRow(settings.searchPageSize, indexing, phoneSearch, actions.openSearch)
        if (models != null && models.models.isNotEmpty()) {
            RowDivider()
            ModelsRow(models, actions.openModels)
        }
    }
    AdvancedSection(settings.momentsPaging) { actions.openPage(SettingsPage.LOADING_MOMENTS) }
    LaunchedEffect(Unit) { actions.refreshServer() }
    ServerSection(settings.serverAddress, settings.serverId, settings.serverVersion)
    if (updates != null) AppUpdatesSection(updates)
    AppVersionLine(appVersion())
}

/** This app's version (versionName: the build's date, as the server's; docs/releases.md), under Your server. */
@Composable
private fun appVersion(): String {
    val context = LocalContext.current
    return remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }
}

@Composable
private fun AppVersionLine(version: String) {
    if (version.isEmpty()) return
    SelectionContainer {
        PageNote(stringResource(R.string.settings_app_version, version), top = 10)
    }
}

/**
 * Your server: where the app reaches it now and, under it, its id (docs/plans/discovery.md): the server is known by it
 * wherever it is, and its version once it answered. All can be selected to copy.
 */
@Composable
private fun ServerSection(address: String, id: String?, version: String?) {
    SectionTitle(stringResource(R.string.settings_server_title))
    SettingsCard {
        SelectionContainer {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                Text(address, color = LibraryColors.OnBackground, style = LibraryType.RowTitle, fontWeight = FontWeight.SemiBold)
                Text(
                    if (id != null) stringResource(R.string.settings_server_id, id) else stringResource(R.string.settings_server_no_id),
                    color = LibraryColors.Muted,
                    style = LibraryType.Caption,
                    fontFamily = if (id != null) FontFamily.Monospace else null,
                )
                if (version != null) Text(stringResource(R.string.settings_server_version, version), color = LibraryColors.Muted, style = LibraryType.Caption)
            }
        }
    }
}

/** Moments: how its rows are made, with the break's length under "By breaks", and how alike a set's photos are. */
@Composable
private fun MomentsPage(settings: SettingsState, actions: SettingsActions) {
    val grouping = settings.grouping
    SectionTitle(stringResource(R.string.settings_grouping_title))
    Column(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .background(LibraryColors.Raised, LibraryShapes.Card)
            .selectableGroup(),
    ) {
        ModeOption(
            title = stringResource(R.string.settings_grouping_by_day),
            body = stringResource(R.string.settings_grouping_by_day_body),
            selected = grouping.mode == GroupingMode.BY_DAY,
            onSelect = { actions.setGroupingMode(GroupingMode.BY_DAY) },
        )
        ModeOption(
            title = stringResource(R.string.settings_grouping_by_gap),
            body = stringResource(R.string.settings_grouping_by_gap_body),
            selected = grouping.mode == GroupingMode.BY_GAP,
            onSelect = { actions.setGroupingMode(GroupingMode.BY_GAP) },
        )
        if (grouping.mode == GroupingMode.BY_GAP) {
            OptionChips {
                TimelineGrouping.GAP_HOURS_OPTIONS.forEach { hours ->
                    Chip(pluralStringResource(R.plurals.settings_gap_hours, hours, hours), grouping.gapHours == hours) { actions.setGapHours(hours) }
                }
            }
        }
    }
    SectionTitle(stringResource(R.string.settings_similarity_title))
    SimilarityCard(settings.similarity, actions)
    // Moved here from Show in the app when it became a status page (Oct 27, 2026). On this phone only.
    SectionTitle(stringResource(R.string.settings_moments_filter_title))
    Card {
        SwitchRow(
            title = stringResource(R.string.settings_filter_bar),
            body = stringResource(R.string.settings_filter_bar_body),
            checked = settings.shownSources.showFilterBar,
            onChange = actions.setShowFilterBar,
        )
        HorizontalDivider(color = LibraryColors.Muted.copy(alpha = 0.2f))
        SwitchRow(
            title = stringResource(R.string.settings_say_hidden),
            body = stringResource(R.string.settings_say_hidden_body),
            checked = settings.shownSources.sayWhatsHidden,
            onChange = actions.setSayWhatsHidden,
        )
    }
    PageNote(stringResource(R.string.settings_shown_stories), top = 10)
}

/** A row that opens a page: its title, how it stands, and a chevron. */
@Composable
internal fun PageRow(title: String, body: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = LibraryColors.OnBackground, style = LibraryType.RowTitle, fontWeight = FontWeight.SemiBold)
            Text(body, color = LibraryColors.Muted, style = LibraryType.Caption)
        }
        Icon(LibraryIcons.ChevronRight, contentDescription = null, tint = LibraryColors.Muted, modifier = Modifier.size(20.dp))
    }
}

/**
 * Your cameras' row: "4 cameras · 1 not yours", "4 cameras" when all are, "Moving 312 photos…" while the server moves
 * some, and "Which cameras were yours" before the list came.
 */
@Composable
private fun camerasSummary(cameras: CamerasState): String {
    val ready = cameras as? CamerasState.Ready ?: return stringResource(R.string.settings_cameras_unknown)
    val format = NumberFormat.getIntegerInstance()
    if (ready.pending > 0) return pluralStringResource(R.plurals.cameras_moving, ready.pending, format.format(ready.pending))
    val count = pluralStringResource(R.plurals.settings_cameras_count, ready.cameras.size, format.format(ready.cameras.size))
    val notYours = ready.cameras.count { !it.mine }
    if (notYours == 0) return count
    return stringResource(R.string.feed_place_time, count, pluralStringResource(R.plurals.settings_cameras_not_yours, notYours, format.format(notYours)))
}

/**
 * Sound folders' row: "3 folders · 2 as Calls", "4 folders · 2 as Calls · 1 as Voice recordings", "3 folders" when none
 * is merged, "Moving 953 files…" while the server moves some, and "Which folders are calls or voice recordings" before
 * the list came.
 */
@Composable
private fun soundFoldersSummary(folders: SoundFoldersState): String {
    val ready = folders as? SoundFoldersState.Ready ?: return stringResource(R.string.settings_sound_folders_unknown)
    val format = NumberFormat.getIntegerInstance()
    if (ready.pending > 0) return pluralStringResource(R.plurals.settings_sound_folders_moving, ready.pending, format.format(ready.pending))
    val calls = ready.folders.count { it.mark == SoundFolderMark.CALL }
    val recordings = ready.folders.count { it.mark == SoundFolderMark.RECORDING }
    return listOfNotNull(
        pluralStringResource(R.plurals.settings_sound_folders_count, ready.folders.size, format.format(ready.folders.size)),
        if (calls > 0) pluralStringResource(R.plurals.settings_sound_folders_as_calls, calls, format.format(calls)) else null,
        if (recordings > 0) pluralStringResource(R.plurals.settings_sound_folders_as_recordings, recordings, format.format(recordings)) else null,
    ).joinToString(" · ")
}

/** Moments' row: "By day · similar at 60%", "New row after 12 hours · similar at 85%". */
@Composable
private fun momentsSummary(settings: SettingsState): String {
    val grouping = settings.grouping
    val rows = if (grouping.mode == GroupingMode.BY_GAP) {
        pluralStringResource(R.plurals.settings_moments_gap_summary, grouping.gapHours, grouping.gapHours)
    } else {
        stringResource(R.string.settings_grouping_by_day)
    }
    return stringResource(R.string.feed_place_time, rows, stringResource(R.string.settings_moments_similar_summary, settings.similarity.percent))
}

@Composable
internal fun RowDivider() = HorizontalDivider(color = LibraryColors.Muted.copy(alpha = 0.2f))

/**
 * A choice chip: the same full pill as Explore's bar, ink when selected and outlined when not. One of a row is chosen
 * at a time, so it has no check mark ([ExploreChip] with a radio button's role).
 */
@Composable
internal fun Chip(label: String, selected: Boolean, onClick: () -> Unit) = ExploreChip(label, selected, role = Role.RadioButton, onClick = onClick)

/** A Settings card, for the screens opened from Settings. */
@Composable
internal fun SettingsCard(content: @Composable () -> Unit) = Card(content)

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().background(LibraryColors.Raised, LibraryShapes.Card)) { content() }
}

@Composable
internal fun SwitchRow(title: String, body: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = checked, onClick = { onChange(!checked) }, role = Role.Switch)
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = LibraryColors.OnBackground, style = LibraryType.RowTitle, fontWeight = FontWeight.SemiBold)
            if (body != null) Text(body, color = LibraryColors.Muted, style = LibraryType.Caption)
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = LibraryColors.OnInverse,
                checkedTrackColor = LibraryColors.Inverse,
                uncheckedThumbColor = LibraryColors.Muted,
                uncheckedTrackColor = LibraryColors.Background,
                uncheckedBorderColor = LibraryColors.Muted,
            ),
        )
    }
}

/** How alike photos must be for a "Look alike" suggestion: a slider in percent, saved when let go. */
@Composable
private fun SimilarityCard(similarity: SimilarityThreshold, actions: SettingsActions) {
    var dragging by remember(similarity.percent) { mutableFloatStateOf(similarity.percent.toFloat()) }
    val range = SimilarityThreshold.RANGE
    Column(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .background(LibraryColors.Raised, LibraryShapes.Card)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.settings_similarity_label),
                color = LibraryColors.OnBackground,
                style = LibraryType.RowTitle,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text("${dragging.toInt()}%", color = LibraryColors.OnBackground, style = LibraryType.RowTitle, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = dragging,
            onValueChange = { dragging = it },
            onValueChangeFinished = { actions.setSimilarityPercent(dragging.toInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = range.last - range.first - 1,
            colors = SliderDefaults.colors(
                thumbColor = LibraryColors.OnBackground,
                activeTrackColor = LibraryColors.OnBackground,
                inactiveTrackColor = LibraryColors.Muted.copy(alpha = 0.3f),
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
        )
        Text(stringResource(R.string.settings_similarity_body), color = LibraryColors.Muted, style = LibraryType.Caption)
        if (!similarity.isDefault) {
            SecondaryButton(stringResource(R.string.settings_similarity_reset, similarity.defaultPercent), actions.resetSimilarity, Modifier.fillMaxWidth().padding(top = 12.dp))
        }
    }
}

/** Hidden and private (Show private media, nudity, sound recordings, WhatsApp, screenshots), with how far the library is in reading the server's list again after a change there. */
@Composable
private fun HiddenRow(syncProgress: SyncProgress?, openHidden: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = openHidden).padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.settings_hidden_title), color = LibraryColors.OnBackground, style = LibraryType.RowTitle, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.settings_hidden_row_body), color = LibraryColors.Muted, style = LibraryType.Caption)
            if (syncProgress != null) {
                val format = NumberFormat.getIntegerInstance()
                Text(
                    stringResource(R.string.settings_hidden_syncing, format.format(syncProgress.done), format.format(syncProgress.total)),
                    color = LibraryColors.OnBackground,
                    style = LibraryType.Caption,
                    modifier = Modifier.padding(top = 6.dp),
                )
                LinearProgressIndicator(
                    progress = { syncProgress.done.toFloat() / syncProgress.total.coerceAtLeast(1) },
                    color = LibraryColors.OnBackground,
                    trackColor = LibraryColors.Muted.copy(alpha = 0.2f),
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp, end = 12.dp),
                )
            }
        }
        Icon(LibraryIcons.Lock, contentDescription = null, tint = LibraryColors.Muted, modifier = Modifier.size(18.dp))
        Icon(LibraryIcons.ChevronRight, contentDescription = null, tint = LibraryColors.Muted, modifier = Modifier.size(20.dp))
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text,
        color = LibraryColors.Muted,
        style = LibraryType.SectionLabel,
        modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 20.dp, bottom = 8.dp).semantics { heading() },
    )
}

@Composable
internal fun ModeOption(title: String, body: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
            .padding(start = 4.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(selectedColor = LibraryColors.OnBackground, unselectedColor = LibraryColors.Muted),
            modifier = Modifier.padding(12.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(title, color = LibraryColors.OnBackground, style = LibraryType.RowTitle, fontWeight = FontWeight.SemiBold)
            Text(body, color = LibraryColors.Muted, style = LibraryType.Caption)
        }
    }
}
