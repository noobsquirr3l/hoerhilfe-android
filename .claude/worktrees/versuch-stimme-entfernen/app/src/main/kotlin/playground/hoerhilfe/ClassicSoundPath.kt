package playground.hoerhilfe

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import kotlin.math.max
import kotlin.math.min

/** Der bisherige Weg über AudioRecord und AudioTrack, unverändert seit 0.4. */
class ClassicSoundPath(
    private val microphoneDevice: AudioDeviceInfo?, private val headphones: AudioDeviceInfo?, private val frameSize: Int,
) : SoundPath {
    private val microphone = openMicrophone()
    private val speaker = try {
        openSpeaker(frameSize)
    } catch (problem: Exception) {
        microphone.release()
        throw problem
    }
    private var samplesRead = 0L
    private var samplesWritten = 0L

    override val description = "bisheriger"
    override val underruns get() = speaker.underrunCount
    override val delayMilliseconds get() = measureDelay(microphone, speaker, samplesRead, samplesWritten)

    init {
        speaker.play()
        microphone.startRecording()
    }

    override fun read(samples: ShortArray, offset: Int, size: Int): Int {
        val count = microphone.read(samples, offset, size)
        check(count >= 0) { "Mikrofon: Fehler $count" }
        samplesRead += count
        return count
    }

    override fun write(samples: ShortArray) {
        val written = speaker.write(samples, 0, samples.size)
        check(written >= 0) { "Kopfhörer-Ausgabe: Fehler $written" }
        samplesWritten += written
    }

    override fun growBuffer() {
        speaker.bufferSizeInFrames = min(speaker.bufferSizeInFrames + frameSize / 2, speaker.bufferCapacityInFrames)
    }

    override fun framesToSkip(): Int {
        val excess = backlog(microphone, samplesRead) - MAXIMUM_BACKLOG
        return if (excess <= 0) 0 else ((excess + frameSize - 1) / frameSize).toInt()
    }

    override fun close() {
        microphone.release()
        speaker.release()
    }

    private fun backlog(microphone: AudioRecord, samplesRead: Long): Long {
        val captured = AudioTimestamp()
        if (microphone.getTimestamp(captured, AudioTimestamp.TIMEBASE_MONOTONIC) != AudioRecord.SUCCESS) return 0
        val sinceTimestamp = (System.nanoTime() - captured.nanoTime) * SAMPLE_RATE / 1_000_000_000
        return captured.framePosition + sinceTimestamp - samplesRead
    }

    /** Zeit vom Eintreffen am Mikrofon bis zur Ausgabe, laut Zeitstempeln von Android. */
    private fun measureDelay(
        microphone: AudioRecord, speaker: AudioTrack, samplesRead: Long, samplesWritten: Long,
    ): Int? {
        val captured = AudioTimestamp()
        val played = AudioTimestamp()
        if (microphone.getTimestamp(captured, AudioTimestamp.TIMEBASE_MONOTONIC) != AudioRecord.SUCCESS) return null
        if (!speaker.getTimestamp(played)) return null
        val captureTime = captured.nanoTime + (samplesRead - captured.framePosition) * NANOSECONDS_PER_SAMPLE
        val playTime = played.nanoTime + (samplesWritten - played.framePosition) * NANOSECONDS_PER_SAMPLE
        return ((playTime - captureTime) / 1e6).toInt()
    }

    @SuppressLint("MissingPermission") // MainActivity startet den Dienst erst mit Erlaubnis.
    private fun openMicrophone(): AudioRecord {
        val source = if (Build.VERSION.SDK_INT >= 29) MediaRecorder.AudioSource.VOICE_PERFORMANCE
        else MediaRecorder.AudioSource.VOICE_RECOGNITION
        val minimumBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val microphone = AudioRecord(
            source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minimumBytes * 2,
        )
        check(microphone.state == AudioRecord.STATE_INITIALIZED) { "Mikrofon ist nicht verfügbar" }
        microphoneDevice?.let { microphone.preferredDevice = it }
        return microphone
    }

    private fun openSpeaker(frameSize: Int): AudioTrack {
        val minimumBytes = AudioTrack.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val speaker = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(max(minimumBytes, frameSize * 2 * 8))
            .build()
        headphones?.let { speaker.preferredDevice = it }
        speaker.bufferSizeInFrames = frameSize * 2
        return speaker
    }

    private companion object {
        const val SAMPLE_RATE = AudioEngine.SAMPLE_RATE
        const val NANOSECONDS_PER_SAMPLE = 1_000_000_000L / SAMPLE_RATE
        const val MAXIMUM_BACKLOG = SAMPLE_RATE * 60L / 1000
    }
}
