package com.egorchenkov.transcriber

import com.k2fsa.sherpa.onnx.OfflineRecognizer

/** One bounded segment from the VAD/diarization pipeline, 16 kHz mono. */
interface SegmentRecognizer : AutoCloseable {
    fun decode(samples: FloatArray): String
}

class SherpaRecognizer(private val recognizer: OfflineRecognizer) : SegmentRecognizer {
    override fun decode(samples: FloatArray): String {
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            recognizer.decode(stream)
            return recognizer.getResult(stream).text
        } finally {
            stream.release()
        }
    }

    override fun close() = recognizer.release()
}
