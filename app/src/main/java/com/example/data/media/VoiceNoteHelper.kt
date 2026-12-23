package com.example.data.media

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import java.io.File

data class RecordedVoiceNote(
    val file: File,
    val uri: Uri,
    val durationMs: Long,
)

class VoiceNoteRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var startedAtMs: Long = 0L

    fun start(): Result<Unit> = runCatching {
        stop()
        val dir = File(context.filesDir, "voice_notes").apply { mkdirs() }
        val file = File(dir, "voice_${System.currentTimeMillis()}.m4a")
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        mr.setAudioSource(MediaRecorder.AudioSource.MIC)
        mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        mr.setAudioEncodingBitRate(64000)
        mr.setAudioSamplingRate(22050)
        mr.setOutputFile(file.absolutePath)
        mr.prepare()
        mr.start()
        recorder = mr
        outputFile = file
        startedAtMs = System.currentTimeMillis()
    }

    fun stop(): RecordedVoiceNote? {
        val mr = recorder ?: return null
        val file = outputFile
        val duration = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(500L)
        recorder = null
        outputFile = null
        return try {
            mr.stop()
            mr.release()
            if (file != null && file.exists()) {
                RecordedVoiceNote(file = file, uri = Uri.fromFile(file), durationMs = duration)
            } else null
        } catch (_: Exception) {
            runCatching { mr.release() }
            null
        }
    }

    fun cancel() {
        val file = outputFile
        stop()
        file?.delete()
    }
}

class AudioPlayerController {
    private var player: MediaPlayer? = null

    fun playUrl(
        url: String,
        speed: Float = 1f,
        onPrepared: (Int) -> Unit = {},
        onComplete: () -> Unit = {},
        onError: (String) -> Unit = {},
    ) {
        release()
        try {
            val mp = MediaPlayer().apply {
                setDataSource(url)
                setOnPreparedListener {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        runCatching { playbackParams = playbackParams.setSpeed(speed) }
                    }
                    it.start()
                    onPrepared(it.duration)
                }
                setOnCompletionListener { onComplete() }
                setOnErrorListener { _, _, _ ->
                    onError("Unable to play audio.")
                    true
                }
                prepareAsync()
            }
            player = mp
        } catch (e: Exception) {
            onError(e.localizedMessage ?: "Audio playback failed.")
        }
    }

    fun pause() {
        runCatching { player?.pause() }
    }

    fun resume() {
        runCatching { player?.start() }
    }

    fun currentPosition(): Int = runCatching { player?.currentPosition ?: 0 }.getOrDefault(0)

    fun isPlaying(): Boolean = runCatching { player?.isPlaying ?: false }.getOrDefault(false)

    fun release() {
        runCatching {
            player?.stop()
            player?.release()
        }
        player = null
    }
}
