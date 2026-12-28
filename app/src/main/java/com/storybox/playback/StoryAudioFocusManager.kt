package com.storybox.playback

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager

/**
 * 自管音频焦点（ExoPlayer handleAudioFocus=false）：
 * - LOSS / LOSS_TRANSIENT：暂停（来电或其他 App 抢占）；
 * - LOSS_TRANSIENT_CAN_DUCK：降低音量；
 * - GAIN：只恢复音量，绝不自动 play()。
 */
class StoryAudioFocusManager(
    private val audioManager: AudioManager,
    private val onPause: () -> Unit,
    private val onDuck: (Boolean) -> Unit
) : AudioManager.OnAudioFocusChangeListener {

    private var hasFocus: Boolean = false
    private val focusRequest: AudioFocusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener(this)
            .build()
    }

    fun hasFocus(): Boolean = hasFocus

    fun request(): Boolean {
        val result = audioManager.requestAudioFocus(focusRequest)
        hasFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return hasFocus
    }

    fun abandon() {
        if (!hasFocus) return
        hasFocus = false
        audioManager.abandonAudioFocusRequest(focusRequest)
        onDuck(false)
    }

    override fun onAudioFocusChange(focusChange: Int) {
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                hasFocus = false
                onDuck(false)
                onPause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> onDuck(true)
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasFocus = true
                onDuck(false)
                // 不调用 play()：通话或焦点恢复后不自动续播
            }
        }
    }
}
