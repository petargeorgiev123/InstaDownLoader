package com.instadownloader.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil.compose.AsyncImage
import com.instadownloader.R
import com.instadownloader.data.DownloadEntity
import com.instadownloader.data.DownloadStatus
import com.instadownloader.domain.message
import com.instadownloader.download.VideoIntents
import com.instadownloader.extract.LinkParser
import com.instadownloader.extract.ParsedLink
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun MainScreen(viewModel: MainViewModel) {
    val accepted by viewModel.noticeAccepted.collectAsState()
    when (accepted) {
        null -> Surface(Modifier.fillMaxSize()) {}
        false -> NoticeScreen(onAccept = viewModel::acceptNotice)
        true -> {
            AskPermissionsOnce(viewModel)
            HomeScreen(viewModel)
        }
    }
}

@Composable
private fun NoticeScreen(onAccept: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.padding(24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Spacer(Modifier.height(48.dp))
            Text(stringResource(R.string.notice_title), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.notice_text), style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.notice_how), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(24.dp))
            Button(onClick = onAccept, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.notice_accept))
            }
        }
    }
}

/** Notification permission (Android 13+) and storage permission (Android 8–9), asked once. */
@Composable
private fun AskPermissionsOnce(viewModel: MainViewModel) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        viewModel.onNotificationPermissionAsked()
    }
    LaunchedEffect(Unit) {
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && viewModel.shouldAskNotificationPermission()) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P && !granted(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
                add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
        if (wanted.isNotEmpty()) launcher.launch(wanted.toTypedArray())
    }
}

private fun granted(context: Context, permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

@Composable
private fun HomeScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val rows by viewModel.history.collectAsState()
    val missing by viewModel.missing.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var link by rememberSaveable { mutableStateOf("") }
    var copied by remember { mutableStateOf<String?>(null) }
    var toDelete by remember { mutableStateOf<DownloadEntity?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        viewModel.messages.collect { snackbar.showSnackbar(context.getString(it)) }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshSession()
        viewModel.refreshMissing()
    }
    LaunchedEffect(rows.size) { viewModel.refreshMissing() }

    val loggedIn by viewModel.loggedIn.collectAsState()
    val loginNeeded by viewModel.loginNeeded.collectAsState()
    val loginLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        viewModel.onLoginFinished()
    }
    val openLogin = { loginLauncher.launch(Intent(context, LoginActivity::class.java)) }
    LaunchedEffect(loginNeeded) {
        if (loginNeeded) {
            viewModel.onLoginRequestHandled()
            openLogin()
        }
    }

    // Android 10+ only lets the focused app read the clipboard.
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) {
        if (focused) copied = clipboardPostLink(context)?.takeIf { it != link.trim() }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(12.dp))
                AccountCard(loggedIn = loggedIn, onLogIn = openLogin, onLogOut = viewModel::logOut)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = link,
                    onValueChange = { link = it },
                    label = { Text(stringResource(R.string.link_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { viewModel.start(link); link = "" }),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { clipboardText(context)?.let { link = it } }) {
                        Text(stringResource(R.string.paste))
                    }
                    copied?.let { url ->
                        AssistChip(
                            onClick = { link = url; copied = null },
                            label = { Text(stringResource(R.string.use_copied_link)) },
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { viewModel.start(link); link = "" }, enabled = link.isNotBlank()) {
                        Text(stringResource(R.string.download))
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.history), style = MaterialTheme.typography.titleMedium)
                if (rows.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.history_empty), style = MaterialTheme.typography.bodyMedium)
                }
            }
            items(rows, key = { it.id }) { row ->
                HistoryRow(
                    row = row,
                    fileMissing = row.shortcode in missing,
                    onOpen = { uri -> open(context, uri) },
                    onShare = { uri -> context.startActivity(VideoIntents.shareChooser(uri)) },
                    onRetry = { viewModel.retry(row) },
                    onCancel = { viewModel.cancel(row) },
                    onDelete = { toDelete = row },
                    onReport = {
                        scope.launch {
                            val text = viewModel.reportText(row.shortcode)
                            if (text == null) {
                                snackbar.showSnackbar(context.getString(R.string.no_report))
                            } else {
                                context.startActivity(
                                    Intent.createChooser(
                                        Intent(Intent.ACTION_SEND)
                                            .setType("text/plain")
                                            .putExtra(Intent.EXTRA_SUBJECT, "InstaDownLoader report ${row.shortcode}")
                                            .putExtra(Intent.EXTRA_TEXT, text),
                                        null,
                                    ),
                                )
                            }
                        }
                    },
                )
                HorizontalDivider()
            }
        }
    }

    toDelete?.let { row ->
        DeleteDialog(
            hasFile = row.fileUri != null && row.shortcode !in missing,
            onConfirm = { alsoFile -> viewModel.delete(row, alsoFile); toDelete = null },
            onDismiss = { toDelete = null },
        )
    }
}

@Composable
private fun AccountCard(loggedIn: Boolean, onLogIn: () -> Unit, onLogOut: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            if (loggedIn) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.logged_in), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = onLogOut) { Text(stringResource(R.string.log_out)) }
                }
            } else {
                Text(stringResource(R.string.login_card_text), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.login_card_warning), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(12.dp))
                Button(onClick = onLogIn, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.login_button)) }
            }
        }
    }
}

@Composable
private fun HistoryRow(
    row: DownloadEntity,
    fileMissing: Boolean,
    onOpen: (Uri) -> Unit,
    onShare: (Uri) -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onReport: () -> Unit,
) {
    val uri = row.fileUri?.let(Uri::parse)
    val playable = row.status == DownloadStatus.DONE && !fileMissing && uri != null
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = playable) { uri?.let(onOpen) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            if (row.thumbnailUrl != null) {
                AsyncImage(
                    model = row.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                row.owner?.let { "@$it" } ?: row.shortcode,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(row.createdAt)),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(statusText(row, fileMissing), style = MaterialTheme.typography.bodySmall, color = statusColor(row, fileMissing))
            if (row.status == DownloadStatus.DOWNLOADING || row.status == DownloadStatus.EXTRACTING) {
                Spacer(Modifier.height(4.dp))
                val p = row.progress
                if (p != null && row.status == DownloadStatus.DOWNLOADING) {
                    LinearProgressIndicator(progress = { p / 100f }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            Row {
                when (row.status) {
                    DownloadStatus.QUEUED, DownloadStatus.EXTRACTING, DownloadStatus.DOWNLOADING ->
                        TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
                    DownloadStatus.DONE -> {
                        if (playable) TextButton(onClick = { uri?.let(onShare) }) { Text(stringResource(R.string.action_share)) }
                        if (fileMissing) TextButton(onClick = onRetry) { Text(stringResource(R.string.action_download_again)) }
                    }
                    DownloadStatus.FAILED -> {
                        TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
                        TextButton(onClick = onReport) { Text(stringResource(R.string.send_report)) }
                    }
                    DownloadStatus.CANCELLED ->
                        TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
                }
                TextButton(onClick = onDelete) { Text(stringResource(R.string.delete)) }
            }
        }
    }
}

@Composable
private fun statusText(row: DownloadEntity, fileMissing: Boolean): String = when (row.status) {
    DownloadStatus.QUEUED -> stringResource(R.string.status_waiting)
    DownloadStatus.EXTRACTING -> stringResource(R.string.status_extracting)
    DownloadStatus.DOWNLOADING -> row.progress?.let { stringResource(R.string.status_downloading, it) }
        ?: stringResource(R.string.status_downloading_unknown)
    DownloadStatus.DONE -> stringResource(if (fileMissing) R.string.status_missing else R.string.status_done)
    DownloadStatus.FAILED -> stringResource(
        R.string.status_failed,
        row.errorType?.let { stringResource(it.message) } ?: "",
    )
    DownloadStatus.CANCELLED -> stringResource(R.string.status_cancelled)
}

@Composable
private fun statusColor(row: DownloadEntity, fileMissing: Boolean) = when {
    row.status == DownloadStatus.FAILED || fileMissing -> MaterialTheme.colorScheme.error
    row.status == DownloadStatus.DONE -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun DeleteDialog(hasFile: Boolean, onConfirm: (alsoFile: Boolean) -> Unit, onDismiss: () -> Unit) {
    var alsoFile by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_title)) },
        text = {
            if (hasFile) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { alsoFile = !alsoFile }) {
                    Checkbox(checked = alsoFile, onCheckedChange = { alsoFile = it })
                    Text(stringResource(R.string.delete_file_too))
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(hasFile && alsoFile) }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) } },
    )
}

private fun open(context: Context, uri: Uri) {
    try {
        context.startActivity(VideoIntents.view(uri))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, R.string.no_player, Toast.LENGTH_SHORT).show()
    }
}

private fun clipboardText(context: Context): String? = runCatching {
    val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip ?: return null
    if (clip.itemCount == 0) null else clip.getItemAt(0).coerceToText(context)?.toString()
}.getOrNull()

/** The clipboard's post link, if it holds one. */
private fun clipboardPostLink(context: Context): String? {
    val text = clipboardText(context) ?: return null
    return (LinkParser.parse(text) as? ParsedLink.Post)?.cleanUrl
}
