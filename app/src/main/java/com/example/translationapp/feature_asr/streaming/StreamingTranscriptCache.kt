package com.example.translationapp.feature_asr.streaming

import java.io.File

class StreamingTranscriptCache(
    dir: File,
    fileName: String = "streaming_transcript.log",
) {
    val file: File = File(dir, fileName)

    init {
        dir.mkdirs()
        if (!file.exists()) file.createNewFile()
    }

    @Synchronized
    fun append(event: StreamingAsrEvent) {
        val lines = buildList {
            add(event.toAsrLine())
            event.mtSignal?.let { add(it.toMtSignalLine()) }
        }
        file.appendText(lines.joinToString(separator = "\n", postfix = "\n"))
    }

    private fun StreamingAsrEvent.toAsrLine(): String {
        val kind = if (isFinal) "final" else "partial"
        val reasonText = reason?.let { " reason=$it" }.orEmpty()
        return "ASR $kind segment=$segmentIndex lang=$lang$reasonText text=$text"
    }

    private fun MtInputSignal.toMtSignalLine(): String =
        "MT signal segment=$segmentIndex lang=$lang startMs=$startMs endMs=$endMs text=$text"
}
