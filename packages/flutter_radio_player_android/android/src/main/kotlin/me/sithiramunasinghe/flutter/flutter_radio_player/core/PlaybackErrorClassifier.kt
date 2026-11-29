package me.sithiramunasinghe.flutter.flutter_radio_player.core

import androidx.media3.common.PlaybackException
import androidx.media3.common.util.StuckPlayerException
import androidx.media3.datasource.HttpDataSource
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerErrorCode
import java.io.IOException
import java.net.SocketTimeoutException

internal class Classification(val code: RadioPlayerErrorCode, val retryable: Boolean, val httpStatus: Int? = null)

internal fun classify(error: PlaybackException): Classification {
    val status = httpStatusOf(error)
    if (causes(error).any { it is InvalidSourceException }) return Classification(RadioPlayerErrorCode.INVALID_SOURCE, retryable = false)
    if (causes(error).any { it is StuckPlayerException }) return Classification(RadioPlayerErrorCode.UNKNOWN, retryable = true)
    return when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
            Classification(RadioPlayerErrorCode.HTTP_STATUS, retryable = status == null || status !in 400..499, httpStatus = status)
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ->
            Classification(RadioPlayerErrorCode.NETWORK, retryable = true)
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_TIMEOUT ->
            Classification(RadioPlayerErrorCode.TIMEOUT, retryable = true)
        PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
            Classification(RadioPlayerErrorCode.UNSUPPORTED_FORMAT, retryable = false)
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED ->
            Classification(RadioPlayerErrorCode.INVALID_SOURCE, retryable = false)
        else -> Classification(RadioPlayerErrorCode.UNKNOWN, retryable = true)
    }
}

internal fun classifyLoadError(error: IOException): Classification {
    val status = httpStatusOf(error)
    return when {
        status != null -> Classification(RadioPlayerErrorCode.HTTP_STATUS, retryable = status !in 400..499, httpStatus = status)
        causes(error).any { it is SocketTimeoutException } -> Classification(RadioPlayerErrorCode.TIMEOUT, retryable = true)
        else -> Classification(RadioPlayerErrorCode.NETWORK, retryable = true)
    }
}

internal fun httpStatusOf(error: Throwable?): Int? =
    causes(error).filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode

internal fun describe(error: Throwable): String {
    val name = (error as? PlaybackException)?.errorCodeName ?: error.javaClass.simpleName
    return error.message?.takeIf { it.isNotBlank() }?.let { "$name: $it" } ?: name
}

private fun causes(error: Throwable?): Sequence<Throwable> = generateSequence(error) { it.cause }
