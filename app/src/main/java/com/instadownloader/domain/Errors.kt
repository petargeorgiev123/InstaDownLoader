package com.instadownloader.domain

import androidx.annotation.StringRes
import com.instadownloader.R
import com.instadownloader.data.ErrorType
import com.instadownloader.extract.ExtractError

fun ExtractError.toErrorType(): ErrorType = when (this) {
    ExtractError.Private -> ErrorType.PRIVATE
    ExtractError.NotFound -> ErrorType.NOT_FOUND
    ExtractError.NoVideo -> ErrorType.NO_VIDEO
    ExtractError.LoginRequired -> ErrorType.LOGIN_REQUIRED
    ExtractError.Blocked -> ErrorType.BLOCKED
    ExtractError.Unrecognized -> ErrorType.UNRECOGNIZED
}

/** Private, deleted and photo posts won't change on retry. */
val ErrorType.isRetryable: Boolean
    get() = this !in setOf(ErrorType.PRIVATE, ErrorType.NOT_FOUND, ErrorType.NO_VIDEO)

@get:StringRes
val ErrorType.message: Int
    get() = when (this) {
        ErrorType.PRIVATE -> R.string.error_private
        ErrorType.NOT_FOUND -> R.string.error_not_found
        ErrorType.NO_VIDEO -> R.string.error_no_video
        ErrorType.LOGIN_REQUIRED -> R.string.error_login_required
        ErrorType.BLOCKED, ErrorType.UNRECOGNIZED -> R.string.error_not_working
        ErrorType.NETWORK -> R.string.error_network
        ErrorType.NO_SPACE -> R.string.error_no_space
    }
