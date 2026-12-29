package com.mustwake.alarm.spiritual.recognition

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WhisperMicrophonePipeline(private val context: Context, private val native: WhisperNativeBridge = WhisperNativeBridge()) {
    suspend fun listen(modelPath: String, languageTag: String, onTranscript: (String?) -> Unit): Nothing = coroutineScope {
        check(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED) { "Microphone permission is required." }
        val queue=Channel<ShortArray>(capacity=4)
        val capture=launch(Dispatchers.IO) {
            val rate=16_000
            val min=AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
            check(min>0) { "Microphone configuration unavailable." }
            val record=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,maxOf(min,rate))
            check(record.state==AudioRecord.STATE_INITIALIZED) { record.release(); "Microphone initialization failed." }
            val segmenter=Pcm16UtteranceSegmenter()
            try {
                record.startRecording()
                val frame=ShortArray(Pcm16UtteranceSegmenter.SAMPLES_PER_FRAME)
                var filled=0
                while(currentCoroutineContext().isActive) {
                    val got=record.read(frame,filled,frame.size-filled)
                    if(got<0) error("Microphone read failed: $got")
                    filled+=got
                    if(filled==frame.size) { segmenter.acceptFrame(frame)?.let { queue.send(it) }; filled=0 }
                }
            } finally { runCatching { record.stop() }; record.release(); queue.close() }
        }
        try {
            for(utterance in queue) {
                val text=withContext(Dispatchers.Default) { native.transcribeNative(modelPath,utterance,languageTag.substringBefore('-').ifBlank{"auto"}) }
                onTranscript(text)
                utterance.fill(0)
            }
        } finally { capture.cancel(); queue.cancel() }
        error("Microphone capture stopped.")
    }
}