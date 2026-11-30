package com.instadownloader.ui

import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.instadownloader.R
import com.instadownloader.data.DownloadEntity
import com.instadownloader.data.DownloadRepository
import com.instadownloader.data.DownloadStatus
import com.instadownloader.data.InstagramSession
import com.instadownloader.data.SettingsRepository
import com.instadownloader.domain.StartDownloadUseCase
import com.instadownloader.domain.StartResult
import com.instadownloader.download.ReportStore
import com.instadownloader.download.VideoStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val startDownload: StartDownloadUseCase,
    private val repository: DownloadRepository,
    private val store: VideoStore,
    private val reports: ReportStore,
    private val session: InstagramSession,
) : ViewModel() {

    /** Text of the failure report of a post, to share with the developer. */
    suspend fun reportText(shortcode: String): String? = withContext(Dispatchers.IO) { reports.read(shortcode) }

    /** null while loading. */
    val noticeAccepted: StateFlow<Boolean?> =
        settings.noticeAccepted.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val history: StateFlow<List<DownloadEntity>> =
        repository.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _missing = MutableStateFlow<Set<String>>(emptySet())
    /** Shortcodes of DONE rows whose file was deleted outside the app. */
    val missing: StateFlow<Set<String>> = _missing.asStateFlow()

    private val _messages = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val messages: SharedFlow<Int> = _messages

    val loggedIn: StateFlow<Boolean> = session.loggedIn

    private val _loginNeeded = MutableStateFlow(false)
    /** True when the screen should open the login page (a shared link is waiting for a session). */
    val loginNeeded: StateFlow<Boolean> = _loginNeeded.asStateFlow()

    /** Link shared before the notice was accepted or before logging in. */
    private var pendingShared: String? = null

    fun onSharedText(text: String) {
        viewModelScope.launch {
            pendingShared = text
            if (settings.noticeAccepted.first()) startPendingOrAskLogin()
        }
    }

    fun acceptNotice() {
        viewModelScope.launch {
            settings.setNoticeAccepted()
            startPendingOrAskLogin()
        }
    }

    fun onLoginRequestHandled() {
        _loginNeeded.value = false
    }

    /** After the login page closes (logged in or not). */
    fun onLoginFinished() {
        if (session.refresh()) startPendingOrAskLogin() else pendingShared = null
    }

    fun refreshSession() {
        session.refresh()
    }

    fun logOut() = session.logOut()

    private fun startPendingOrAskLogin() {
        val text = pendingShared ?: return
        if (session.refresh()) {
            pendingShared = null
            start(text)
        } else {
            _loginNeeded.value = true
        }
    }

    suspend fun shouldAskNotificationPermission(): Boolean = !settings.notificationPermissionAsked.first()

    fun onNotificationPermissionAsked() {
        viewModelScope.launch { settings.setNotificationPermissionAsked() }
    }

    fun start(text: String) {
        viewModelScope.launch {
            @StringRes val message = when (startDownload(text)) {
                is StartResult.Started -> R.string.download_started
                StartResult.NotInstagram -> R.string.not_instagram_link
                is StartResult.AlreadyDownloaded -> R.string.already_downloaded
            }
            _messages.emit(message)
        }
    }

    fun retry(row: DownloadEntity) {
        viewModelScope.launch { startDownload.restart(row.shortcode) }
    }

    fun cancel(row: DownloadEntity) {
        viewModelScope.launch { startDownload.cancel(row.shortcode) }
    }

    fun delete(row: DownloadEntity, alsoFile: Boolean) {
        viewModelScope.launch {
            if (row.status !in FINISHED) startDownload.cancel(row.shortcode)
            if (alsoFile) row.fileUri?.let { withContext(Dispatchers.IO) { store.delete(Uri.parse(it)) } }
            withContext(Dispatchers.IO) { reports.delete(row.shortcode) }
            repository.delete(row.shortcode)
        }
    }

    fun refreshMissing() {
        viewModelScope.launch {
            val rows = history.value.ifEmpty { repository.observeAll().first() }
            _missing.value = withContext(Dispatchers.IO) {
                rows.filter { it.status == DownloadStatus.DONE }
                    .filter { row -> row.fileUri?.let { !store.exists(Uri.parse(it)) } ?: true }
                    .map { it.shortcode }
                    .toSet()
            }
        }
    }

    private companion object {
        val FINISHED = setOf(DownloadStatus.DONE, DownloadStatus.FAILED, DownloadStatus.CANCELLED)
    }
}
