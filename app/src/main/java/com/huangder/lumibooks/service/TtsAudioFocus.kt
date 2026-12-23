package com.huangder.lumibooks.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.huangder.lumibooks.tts.TtsController
import com.huangder.lumibooks.tts.TtsPlaybackState

/** 音频焦点变化后要执行的动作，抽成纯函数以便单测。 */
internal enum class TtsAudioFocusAction {
    IGNORE,
    PAUSE_FOR_TRANSIENT_LOSS,
    PAUSE_FOR_PERMANENT_LOSS,
    RESUME_AFTER_LOSS
}

internal fun ttsAudioFocusActionForChange(
    change: Int,
    pausedForLoss: Boolean
): TtsAudioFocusAction = when (change) {
    AudioManager.AUDIOFOCUS_LOSS -> TtsAudioFocusAction.PAUSE_FOR_PERMANENT_LOSS
    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> TtsAudioFocusAction.PAUSE_FOR_TRANSIENT_LOSS
    AudioManager.AUDIOFOCUS_GAIN ->
        if (pausedForLoss) TtsAudioFocusAction.RESUME_AFTER_LOSS else TtsAudioFocusAction.IGNORE
    else -> TtsAudioFocusAction.IGNORE
}

internal fun shouldHoldTtsAudioFocus(
    playbackState: TtsPlaybackState,
    usesSystemEngine: Boolean,
    pausedForLoss: Boolean,
    allowConcurrentPlayback: Boolean = false
): Boolean = !allowConcurrentPlayback && usesSystemEngine && (
    playbackState == TtsPlaybackState.PLAYING ||
        playbackState == TtsPlaybackState.INITIALIZING ||
        pausedForLoss
    )

/**
 * 系统 TTS 引擎播放时自身不持有音频焦点，部分机型因此把耳机媒体按键路由给“上次播放音频的应用”。
 * 听书（系统引擎）播放期间由本控制器持有可 duck 焦点，让背景音乐可继续播放；
 * 暂时失去焦点（包括 duck 请求）时暂停语音，焦点恢复后按会话播放意图继续。
 *
 * AI/第三方 TTS 引擎由它自己的播放器管理焦点，这里不重复请求。
 */
internal class TtsAudioFocusController(
    context: Context,
    private val ttsController: TtsController
) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private var focusRequest: AudioFocusRequest? = null
    private var allowConcurrentPlayback = false
    private var holding = false
    private var focusGeneration = 0L

    private fun listener(generation: Long) = AudioManager.OnAudioFocusChangeListener { change ->
        if (generation != focusGeneration || allowConcurrentPlayback) return@OnAudioFocusChangeListener
        val action = ttsAudioFocusActionForChange(change, ttsController.pausedForAudioFocus.value)
        logTtsServiceEvent(
            event = "audio_focus_changed",
            controller = ttsController,
            attributes = mapOf(
                "change" to change,
                "action" to action.name,
                "holding" to holding,
                "outputTypes" to outputDeviceTypes()
            )
        )
        ttsController.onSystemAudioFocusChanged(change)
    }

    /** 按当前会话状态与引擎类型同步焦点持有状态。 */
    fun update(playbackState: TtsPlaybackState, usesSystemEngine: Boolean, pausedForLoss: Boolean, allowConcurrentPlayback: Boolean = false) {
        this.allowConcurrentPlayback = allowConcurrentPlayback
        val shouldHold = shouldHoldTtsAudioFocus(
            playbackState = playbackState,
            usesSystemEngine = usesSystemEngine,
            pausedForLoss = pausedForLoss,
            allowConcurrentPlayback = allowConcurrentPlayback
        )
        logTtsServiceEvent(
            event = "audio_focus_policy_evaluated",
            controller = ttsController,
            attributes = mapOf(
                "playbackState" to playbackState.name,
                "usesSystemEngine" to usesSystemEngine,
                "shouldHold" to shouldHold,
                "currentlyHolding" to holding,
                "pausedForLoss" to pausedForLoss,
                "outputTypes" to outputDeviceTypes()
            )
        )
        if (shouldHold) acquire() else release()
    }

    fun release() {
        if (!holding && focusRequest == null) return
        focusGeneration++
        val abandonResult = focusRequest?.let { request ->
            runCatching { audioManager.abandonAudioFocusRequest(request) }.getOrNull()
        }
        logTtsServiceEvent(
            event = "audio_focus_released",
            controller = ttsController,
            attributes = mapOf(
                "wasHolding" to holding,
                "abandonResult" to abandonResult,
                "outputTypes" to outputDeviceTypes()
            )
        )
        focusRequest = null
        holding = false
    }

    private fun acquire() {
        if (holding) return
        val generation = ++focusGeneration
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener(listener(generation), mainHandler)
            .build()
        val result = runCatching { audioManager.requestAudioFocus(request) }
            .getOrElse { error ->
                Log.w(TAG, "Unable to request audio focus for TTS playback", error)
                logTtsServiceEvent(
                    event = "audio_focus_request_failed",
                    controller = ttsController,
                    throwable = error,
                    level = com.huangder.lumibooks.util.diagnostics.DiagnosticLevel.WARN,
                    result = "exception"
                )
                AudioManager.AUDIOFOCUS_REQUEST_FAILED
            }
        focusRequest = request
        holding = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!holding) {
            Log.i(TAG, "Audio focus not granted for TTS playback (result=$result)")
        }
        logTtsServiceEvent(
            event = "audio_focus_requested",
            controller = ttsController,
            attributes = mapOf(
                "requestResult" to result,
                "granted" to holding,
                "outputTypes" to outputDeviceTypes()
            ),
            level = if (holding) {
                com.huangder.lumibooks.util.diagnostics.DiagnosticLevel.INFO
            } else {
                com.huangder.lumibooks.util.diagnostics.DiagnosticLevel.WARN
            },
            result = if (holding) "granted" else "denied"
        )
    }

    private fun outputDeviceTypes(): String = runCatching {
        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .map { it.type }
            .distinct()
            .sorted()
            .joinToString(",")
            .ifEmpty { "none" }
    }.getOrDefault("unavailable")

    private companion object {
        const val TAG = "TtsAudioFocus"
    }
}
