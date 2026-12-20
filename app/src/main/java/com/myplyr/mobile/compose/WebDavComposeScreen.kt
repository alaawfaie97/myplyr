package com.myplyr.mobile.compose

import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.myplyr.mobile.R
import com.myplyr.mobile.SettingsStore
import com.myplyr.mobile.UiPolish
import com.myplyr.mobile.WebDavActivity
import com.myplyr.mobile.WebDavClient
import java.util.Locale

data class WebDavCrumbUi(
    val index: Int,
    val name: String,
    val isLast: Boolean
)

data class WebDavFolderEntryUi(
    val entry: WebDavClient.DavEntry,
    val name: String,
    val isDirectory: Boolean,
    val isAudio: Boolean,
    val metaLine: String,
    val sidecarBadge: String?
)

data class WebDavUiState(
    val themeId: String = SettingsStore.THEME_DEFAULT,
    val browsing: Boolean = false,
    val title: String = "",
    val subtitle: String = "",
    val crumbs: List<WebDavCrumbUi> = emptyList(),
    val servers: List<WebDavActivity.DavServer> = emptyList(),
    val entries: List<WebDavFolderEntryUi> = emptyList(),
    val isLoading: Boolean = false,
    val errorText: String? = null,
    val testStatusMessage: String? = null,
    val testStatusSuccess: Boolean = true
)

interface WebDavActions {
    fun onNavigateBack()
    fun onRefreshFolder()
    fun onClickCrumb(index: Int)
    fun onOpenServer(server: WebDavActivity.DavServer)
    fun onSaveServer(existing: WebDavActivity.DavServer?, name: String, url: String, username: String, password: String)
    fun onTestConnection(url: String, username: String, password: String)
    fun onClearTestStatus()
    fun onDeleteServer(server: WebDavActivity.DavServer)
    fun onOpenFolder(entry: WebDavClient.DavEntry)
    fun onPlayMedia(entry: WebDavClient.DavEntry)
}

class WebDavComposeController internal constructor(
    private val uiState: MutableState<WebDavUiState>
) {
    fun updateState(newState: WebDavUiState) {
        uiState.value = newState
    }
}

object WebDavComposeHost {

    @JvmStatic
    fun attach(
        activity: AppCompatActivity,
        initialState: WebDavUiState,
        actions: WebDavActions
    ): WebDavComposeController {
        configureComposeEdgeToEdge(activity, initialState.themeId)
        val uiState = mutableStateOf(initialState)
        attachComposeContent(activity) {
            val state = uiState.value
            MyPlyrComposeTheme(themeId = state.themeId) {
                WebDavComposeScreen(state = state, actions = actions)
            }
        }
        return WebDavComposeController(uiState)
    }
}

private enum class WebDavEntryFilter { ALL, FOLDERS, MEDIA }

@Composable
private fun WebDavComposeScreen(
    state: WebDavUiState,
    actions: WebDavActions
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val config = LocalConfiguration.current
    val spanCount = homeUxGridSpan(config.screenWidthDp)

    var editingServer by remember { mutableStateOf<Pair<Boolean, WebDavActivity.DavServer?>?>(null) }
    var deleteServerCandidate by remember { mutableStateOf<WebDavActivity.DavServer?>(null) }
    var folderQuery by remember(state.title) { mutableStateOf("") }
    var entryFilter by remember(state.title) { mutableStateOf(WebDavEntryFilter.ALL) }

    val crumbListState = rememberLazyListState()
    LaunchedEffect(state.crumbs.size) {
        if (state.crumbs.isNotEmpty()) {
            crumbListState.animateScrollToItem(state.crumbs.lastIndex)
        }
    }

    val filteredEntries = remember(state.entries, folderQuery, entryFilter) {
        val q = folderQuery.trim().lowercase(Locale.ROOT)
        state.entries.filter { item ->
            val kindOk = when (entryFilter) {
                WebDavEntryFilter.ALL -> true
                WebDavEntryFilter.FOLDERS -> item.isDirectory
                WebDavEntryFilter.MEDIA -> !item.isDirectory
            }
            if (!kindOk) return@filter false
            q.isEmpty() || item.name.lowercase(Locale.ROOT).contains(q)
        }
    }

    MyPlyrCinemaScreenBackground(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .homeUxCutoutHorizontal()
            ) {
                MyPlyrTopBar(
                    title = state.title.ifEmpty { stringResource(R.string.webdav_title) },
                    subtitle = state.subtitle.takeIf { it.isNotEmpty() },
                    onBack = actions::onNavigateBack,
                    actions = {
                        if (state.browsing) {
                            MyPlyrCircleIconButton(
                                iconRes = R.drawable.ic_refresh,
                                contentDescription = stringResource(R.string.webdav_refresh),
                                onClick = actions::onRefreshFolder
                            )
                        }
                    }
                )

                // Folder Breadcrumbs (auto-scrolling + autoMirrored vector separator)
                if (state.browsing && state.crumbs.isNotEmpty()) {
                    Surface(
                        shape = CircleShape,
                        color = colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                    ) {
                        LazyRow(
                            state = crumbListState,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            itemsIndexed(state.crumbs) { idx, crumb ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (idx == 0) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_folder),
                                            contentDescription = null,
                                            tint = if (crumb.isLast) colorScheme.primary else colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                    Text(
                                        text = crumb.name,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (crumb.isLast) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (crumb.isLast) colorScheme.primary else colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable(enabled = !crumb.isLast) {
                                                UiPolish.performLightHaptic(hostView)
                                                actions.onClickCrumb(crumb.index)
                                            }
                                            .padding(horizontal = 6.dp, vertical = 3.dp)
                                    )
                                    if (!crumb.isLast) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_chevron_end),
                                            contentDescription = null,
                                            tint = colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    when {
                        state.isLoading -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.webdav_loading),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                                MyPlyrShimmerListPlaceholder(rowCount = 5)
                            }
                        }

                        state.errorText != null -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                MyPlyrEmptyStateCard(
                                    iconRes = R.drawable.ic_folder,
                                    title = state.errorText,
                                    subtitle = "",
                                    primaryLabel = stringResource(R.string.iptv_retry),
                                    onPrimaryClick = actions::onRefreshFolder
                                )
                            }
                        }

                        !state.browsing && state.servers.isEmpty() -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                MyPlyrEmptyStateCard(
                                    iconRes = R.drawable.ic_folder,
                                    title = stringResource(R.string.webdav_empty_servers_title),
                                    subtitle = stringResource(R.string.webdav_empty_servers_subtitle),
                                    primaryLabel = stringResource(R.string.webdav_add_server),
                                    onPrimaryClick = {
                                        actions.onClearTestStatus()
                                        editingServer = true to null
                                    }
                                )
                            }
                        }

                        !state.browsing -> {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(spanCount),
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 92.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                itemsIndexed(
                                    items = state.servers,
                                    key = { idx, s -> "dav_srv_${s.id}_$idx" }
                                ) { _, srv ->
                                    val isHttps = srv.url.orEmpty().trim().lowercase(Locale.ROOT).startsWith("https://")
                                    MyPlyrMediaListCard(
                                        title = srv.name.orEmpty(),
                                        subtitle = bidiLtr(srv.url.orEmpty()),
                                        accentStripeColor = if (isHttps) extras.success else extras.warning,
                                        onClick = { actions.onOpenServer(srv) },
                                        modifier = Modifier.animateItem(),
                                        leadingContent = {
                                            Surface(
                                                shape = CircleShape,
                                                color = colorScheme.primary.copy(alpha = 0.14f),
                                                modifier = Modifier.size(44.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        painter = painterResource(R.drawable.ic_folder),
                                                        contentDescription = null,
                                                        tint = colorScheme.primary,
                                                        modifier = Modifier.size(21.dp)
                                                    )
                                                }
                                            }
                                        },
                                        badgesContent = {
                                            MyPlyrBadgePill(
                                                text = stringResource(
                                                    if (isHttps) R.string.webdav_protocol_https else R.string.webdav_protocol_http
                                                ),
                                                containerColor = if (isHttps) extras.successContainer else extras.warningContainer,
                                                contentColor = if (isHttps) extras.success else extras.warning
                                            )
                                            if (!srv.username.isNullOrBlank()) {
                                                MyPlyrBadgePill(
                                                    text = stringResource(R.string.webdav_auth_pill),
                                                    containerColor = colorScheme.surfaceContainerHighest,
                                                    contentColor = colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        trailingContent = {
                                            MyPlyrCircleIconButton(
                                                iconRes = R.drawable.ic_settings,
                                                contentDescription = stringResource(R.string.webdav_edit_server),
                                                onClick = {
                                                    actions.onClearTestStatus()
                                                    editingServer = true to srv
                                                },
                                                size = 40.dp,
                                                iconSize = 18.dp
                                            )
                                            MyPlyrCircleIconButton(
                                                iconRes = R.drawable.ic_delete,
                                                contentDescription = stringResource(R.string.delete),
                                                onClick = { deleteServerCandidate = srv },
                                                iconTint = extras.danger,
                                                size = 40.dp,
                                                iconSize = 18.dp
                                            )
                                        }
                                    )
                                }
                                item(span = { GridItemSpan(spanCount) }, key = "nav_pad") {
                                    Spacer(modifier = Modifier.navigationBarsPadding())
                                }
                            }
                        }

                        state.entries.isEmpty() -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                MyPlyrEmptyStateCard(
                                    iconRes = R.drawable.ic_folder,
                                    title = stringResource(R.string.webdav_empty_folder),
                                    subtitle = ""
                                )
                            }
                        }

                        else -> {
                            Column(modifier = Modifier.fillMaxSize()) {
                                if (state.entries.size >= 4) {
                                    MyPlyrSearchBar(
                                        query = folderQuery,
                                        onQueryChange = { folderQuery = it },
                                        placeholder = stringResource(R.string.webdav_folder_search_hint),
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                                    )
                                    val hasDirs = state.entries.any { it.isDirectory }
                                    val hasMedia = state.entries.any { !it.isDirectory }
                                    if (hasDirs && hasMedia) {
                                        MyPlyrFilterChipRow(
                                            items = listOf(
                                                WebDavEntryFilter.ALL to stringResource(R.string.webdav_filter_all),
                                                WebDavEntryFilter.FOLDERS to stringResource(R.string.webdav_filter_folders),
                                                WebDavEntryFilter.MEDIA to stringResource(R.string.webdav_filter_media)
                                            ),
                                            selected = entryFilter,
                                            onSelect = { entryFilter = it },
                                            contentPadding = PaddingValues(horizontal = 14.dp),
                                            modifier = Modifier.padding(vertical = 4.dp)
                                        )
                                    }
                                }

                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(spanCount),
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .imePadding(),
                                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 24.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    itemsIndexed(
                                        items = filteredEntries,
                                        key = { idx, e -> "dav_entry_${e.name}_${e.isDirectory}_$idx" }
                                    ) { _, item ->
                                        val iconRes = when {
                                            item.isDirectory -> R.drawable.ic_folder
                                            item.isAudio -> R.drawable.ic_audio
                                            else -> R.drawable.ic_video
                                        }
                                        val extBadge = if (!item.isDirectory) {
                                            item.entry.getExtension().takeIf { it.isNotBlank() }?.uppercase(Locale.ROOT)
                                        } else null

                                        MyPlyrMediaListCard(
                                            title = item.name,
                                            subtitle = bidiLtr(item.metaLine),
                                            accentStripeColor = if (item.isDirectory) extras.info else colorScheme.primary,
                                            onClick = {
                                                if (item.isDirectory) actions.onOpenFolder(item.entry)
                                                else actions.onPlayMedia(item.entry)
                                            },
                                            modifier = Modifier.animateItem(),
                                            leadingContent = {
                                                Surface(
                                                    shape = RoundedCornerShape(12.dp),
                                                    color = if (item.isDirectory) extras.infoContainer else colorScheme.primary.copy(alpha = 0.14f),
                                                    modifier = Modifier.size(42.dp)
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(
                                                            painter = painterResource(iconRes),
                                                            contentDescription = null,
                                                            tint = if (item.isDirectory) extras.info else colorScheme.primary,
                                                            modifier = Modifier.size(20.dp)
                                                        )
                                                    }
                                                }
                                            },
                                            badgesContent = if (extBadge != null || item.sidecarBadge != null) {
                                                {
                                                    if (extBadge != null) {
                                                        MyPlyrBadgePill(
                                                            text = bidiLtr(extBadge),
                                                            containerColor = colorScheme.surfaceContainerHighest,
                                                            contentColor = colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                    if (item.sidecarBadge != null) {
                                                        MyPlyrBadgePill(
                                                            text = bidiLtr(item.sidecarBadge),
                                                            containerColor = extras.arabicBadgeBg,
                                                            contentColor = extras.arabicBadgeText
                                                        )
                                                    }
                                                }
                                            } else null,
                                            trailingContent = {
                                                if (item.isDirectory) {
                                                    Icon(
                                                        painter = painterResource(R.drawable.ic_chevron_end),
                                                        contentDescription = null,
                                                        tint = colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                } else {
                                                    MyPlyrCircleIconButton(
                                                        iconRes = R.drawable.ic_play,
                                                        contentDescription = stringResource(R.string.iptv_play_btn),
                                                        onClick = { actions.onPlayMedia(item.entry) },
                                                        containerColor = colorScheme.primary.copy(alpha = 0.14f),
                                                        iconTint = colorScheme.primary,
                                                        borderColor = colorScheme.primary.copy(alpha = 0.35f),
                                                        size = 40.dp,
                                                        iconSize = 18.dp
                                                    )
                                                }
                                            }
                                        )
                                    }
                                    item(span = { GridItemSpan(spanCount) }, key = "nav_pad2") {
                                        Spacer(modifier = Modifier.navigationBarsPadding())
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (!state.browsing) {
                FloatingActionButton(
                    onClick = {
                        UiPolish.performLightHaptic(hostView)
                        actions.onClearTestStatus()
                        editingServer = true to null
                    },
                    containerColor = colorScheme.primary,
                    contentColor = contrastForegroundFor(colorScheme.primary),
                    shape = RoundedCornerShape(18.dp),
                    elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 8.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .homeUxCutoutHorizontal()
                        .navigationBarsPadding()
                        .padding(18.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_add),
                        contentDescription = stringResource(R.string.webdav_add_server),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }

    val editPair = editingServer
    if (editPair != null) {
        WebDavServerDialog(
            existing = editPair.second,
            testStatusMessage = state.testStatusMessage,
            testStatusSuccess = state.testStatusSuccess,
            onDismiss = {
                actions.onClearTestStatus()
                editingServer = null
            },
            onTest = actions::onTestConnection,
            onSave = { name, url, user, pass ->
                editingServer = null
                actions.onSaveServer(editPair.second, name, url, user, pass)
            }
        )
    }

    val delSrv = deleteServerCandidate
    if (delSrv != null) {
        MyPlyrConfirmDialog(
            title = stringResource(R.string.webdav_delete_server),
            message = stringResource(R.string.webdav_delete_confirm, delSrv.name.orEmpty()),
            confirmText = stringResource(R.string.delete),
            dismissText = stringResource(R.string.cancel),
            isDestructive = true,
            onConfirm = {
                deleteServerCandidate = null
                actions.onDeleteServer(delSrv)
            },
            onDismiss = { deleteServerCandidate = null }
        )
    }
}

@Composable
private fun WebDavServerDialog(
    existing: WebDavActivity.DavServer?,
    testStatusMessage: String?,
    testStatusSuccess: Boolean,
    onDismiss: () -> Unit,
    onTest: (url: String, user: String, pass: String) -> Unit,
    onSave: (name: String, url: String, user: String, pass: String) -> Unit
) {
    val extras = MyPlyrThemeExtras.colors
    var name by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
    var url by remember(existing) { mutableStateOf(existing?.url ?: "https://") }
    var user by remember(existing) { mutableStateOf(existing?.username.orEmpty()) }
    var pass by remember(existing) { mutableStateOf(existing?.password.orEmpty()) }
    var localError by remember(existing) { mutableStateOf<String?>(null) }
    val invalidUrlMsg = stringResource(R.string.webdav_invalid_url)
    val testingMsg = stringResource(R.string.webdav_testing)
    val isTesting = testStatusMessage == testingMsg

    MyPlyrFormDialog(
        title = stringResource(if (existing == null) R.string.webdav_add_server else R.string.webdav_edit_server),
        confirmText = stringResource(R.string.save),
        onConfirm = {
            val trimmedUrl = url.trim()
            if (!WebDavClient.isValidHttpUrl(trimmedUrl)) {
                localError = invalidUrlMsg
            } else {
                localError = null
                onSave(name.trim(), trimmedUrl, user.trim(), pass)
            }
        },
        onDismiss = onDismiss
    ) {
        MyPlyrTextField(
            value = name,
            onValueChange = { name = it },
            label = stringResource(R.string.webdav_server_name_hint),
            leadingIconRes = R.drawable.ic_folder
        )
        MyPlyrTextField(
            value = url,
            onValueChange = {
                url = it
                localError = null
            },
            label = stringResource(R.string.webdav_server_url_hint),
            isLtrValue = true,
            leadingIconRes = R.drawable.ic_copy_link
        )
        MyPlyrTextField(
            value = user,
            onValueChange = { user = it },
            label = stringResource(R.string.webdav_username_hint),
            isLtrValue = true,
            leadingIconRes = R.drawable.ic_stremio_account
        )
        OutlinedTextField(
            value = pass,
            onValueChange = { pass = it },
            label = { Text(stringResource(R.string.webdav_password_hint)) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
            visualTransformation = PasswordVisualTransformation(),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedButton(
            onClick = {
                localError = null
                onTest(url.trim(), user.trim(), pass)
            },
            enabled = !isTesting,
            shape = CircleShape,
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
        ) {
            if (isTesting) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.size(8.dp))
            }
            Text(stringResource(R.string.webdav_test_connection))
        }
        val activeMsg = localError ?: testStatusMessage
        val isSuccess = localError == null && testStatusSuccess
        if (!activeMsg.isNullOrEmpty()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isSuccess) extras.successContainer else extras.dangerContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = activeMsg,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isSuccess) extras.success else extras.danger,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }
    }
}
