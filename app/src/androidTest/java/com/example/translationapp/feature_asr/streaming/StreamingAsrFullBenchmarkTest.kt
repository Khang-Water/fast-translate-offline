package com.example.translationapp.feature_asr.streaming

import android.os.Debug
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.translationapp.audio.WavReader
import com.example.translationapp.engine.Lang
import com.example.translationapp.feature_asr.AsrRegistry
import com.example.translationapp.feature_asr.benchmark.ErrorRate
import java.io.File
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StreamingAsrFullBenchmarkTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val registry = AsrRegistry(context)
    private val wavReader = WavReader()

    @After
    fun tearDown() {
        registry.release()
    }

    @Test
    fun runExternalManifestBenchmark() {
        val internalRoot = File(context.filesDir, "streaming_benchmark")
        val externalRoot = requireNotNull(context.getExternalFilesDir("streaming_benchmark")) {
            "External files dir is not available"
        }
        val root = if (File(internalRoot, "manifest.csv").isFile) internalRoot else externalRoot
        val manifest = File(root, "manifest.csv")
        assertTrue("Missing streaming benchmark manifest: ${manifest.absolutePath}", manifest.isFile)

        val rows = readManifest(manifest)
        assertTrue("Streaming benchmark manifest is empty", rows.isNotEmpty())

        val output = File(root, "streaming_asr_full_results.csv")
        val transcriptDir = File(root, "transcripts").also { it.mkdirs() }
        output.printWriter(Charsets.UTF_8).use { writer ->
            writer.println(BenchmarkRow.CSV_HEADER)
            rows.forEachIndexed { index, row ->
                writer.println(runOne(root, transcriptDir, index, row).toCsvRow())
                writer.flush()
            }
        }

        assertTrue("Missing streaming benchmark output: ${output.absolutePath}", output.isFile)
    }

    private fun runOne(root: File, transcriptDir: File, index: Int, row: ManifestRow): BenchmarkRow {
        val audioFile = File(root, row.audioFile)
        val events = mutableListOf<TimedEvent>()
        val startedAt = System.nanoTime()
        return runCatching {
            val wav = audioFile.inputStream().use { wavReader.read(it) }
            val cacheFileName = "stream_${index}_${row.language}_${audioFile.nameWithoutExtension}.log"
            val session = StreamingAsrSession(
                lang = row.language.toLang(),
                registry = registry,
                transcriptCache = StreamingTranscriptCache(transcriptDir, cacheFileName),
                onEvent = { event ->
                    events.add(TimedEvent((System.nanoTime() - startedAt) / 1_000_000, event))
                },
            )
            val result = try {
                session.prepare()
                feedChunks(session, wav.pcm, wav.sampleRate)
                session.finish()
            } finally {
                session.release()
            }
            val wallMs = ((System.nanoTime() - startedAt) / 1_000_000).coerceAtLeast(1)
            val audioMs = if (wav.sampleRate > 0) wav.pcm.size * 1000L / wav.sampleRate else 0L
            val firstEventMs = events.firstOrNull()?.timeMs
            val firstFinalMs = events.firstOrNull { it.event.isFinal }?.timeMs
            val partialCount = events.count { !it.event.isFinal }
            val finalCount = events.count { it.event.isFinal }
            val wer = if (row.language.equals("ZH", ignoreCase = true)) {
                ErrorRate.cjkCharacterWordErrorRate(row.referenceText, result.text)
            } else {
                ErrorRate.wordErrorRate(row.referenceText, result.text)
            }
            val cer = ErrorRate.charErrorRate(row.referenceText, result.text)
            BenchmarkRow(
                language = row.language,
                dataset = row.dataset,
                split = row.split,
                domain = row.domain,
                audioFile = row.audioFile,
                audioMs = audioMs,
                wallMs = wallMs,
                inferenceMs = result.latencyMs,
                rtfWall = wallMs.toDouble() / audioMs.coerceAtLeast(1).toDouble(),
                rtfInference = result.latencyMs.toDouble() / audioMs.coerceAtLeast(1).toDouble(),
                firstEventMs = firstEventMs,
                firstFinalMs = firstFinalMs,
                partialEvents = partialCount,
                finalEvents = finalCount,
                ramMb = currentPssMb(),
                transcript = result.text,
                referenceText = row.referenceText,
                wer = wer,
                cer = cer,
                error = "",
            )
        }.getOrElse { error ->
            val wallMs = ((System.nanoTime() - startedAt) / 1_000_000).coerceAtLeast(1)
            BenchmarkRow(
                language = row.language,
                dataset = row.dataset,
                split = row.split,
                domain = row.domain,
                audioFile = row.audioFile,
                audioMs = 0L,
                wallMs = wallMs,
                inferenceMs = 0L,
                rtfWall = 0.0,
                rtfInference = 0.0,
                firstEventMs = null,
                firstFinalMs = null,
                partialEvents = events.count { !it.event.isFinal },
                finalEvents = events.count { it.event.isFinal },
                ramMb = currentPssMb(),
                transcript = "",
                referenceText = row.referenceText,
                wer = null,
                cer = null,
                error = error.stackTraceToString().lineSequence().firstOrNull().orEmpty(),
            )
        }
    }

    private fun feedChunks(session: StreamingAsrSession, pcm: ShortArray, sampleRate: Int) {
        val chunkSamples = (sampleRate / 10).coerceAtLeast(1)
        var offset = 0
        while (offset < pcm.size) {
            val end = minOf(offset + chunkSamples, pcm.size)
            session.acceptPcm(pcm.copyOfRange(offset, end), sampleRate)
            offset = end
        }
    }

    private fun readManifest(file: File): List<ManifestRow> {
        val lines = file.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
        if (lines.isEmpty()) return emptyList()
        val header = parseCsvLine(lines.first()).map { it.trim().removePrefix("\uFEFF") }
        return lines.drop(1).map { line ->
            val values = parseCsvLine(line)
            val map = header.zip(values).toMap()
            ManifestRow(
                language = map.getValue("language"),
                audioFile = map.getValue("audio_file"),
                referenceText = map.getValue("reference_text"),
                dataset = map.getValue("dataset"),
                split = map.getValue("split"),
                domain = map.getValue("domain"),
            )
        }
    }

    private fun parseCsvLine(line: String): List<String> {
        val out = mutableListOf<String>()
        val current = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && quoted && i + 1 < line.length && line[i + 1] == '"' -> {
                    current.append('"')
                    i++
                }
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> {
                    out.add(current.toString())
                    current.clear()
                }
                else -> current.append(c)
            }
            i++
        }
        out.add(current.toString())
        return out
    }

    private fun String.toLang(): Lang =
        when (uppercase(Locale.US)) {
            "VI" -> Lang.VI
            "ZH" -> Lang.ZH
            else -> Lang.EN
        }

    private fun currentPssMb(): Long? =
        runCatching {
            val info = Debug.MemoryInfo()
            Debug.getMemoryInfo(info)
            info.totalPss / 1024L
        }.getOrNull()

    private data class ManifestRow(
        val language: String,
        val audioFile: String,
        val referenceText: String,
        val dataset: String,
        val split: String,
        val domain: String,
    )

    private data class TimedEvent(
        val timeMs: Long,
        val event: StreamingAsrEvent,
    )

    private data class BenchmarkRow(
        val language: String,
        val dataset: String,
        val split: String,
        val domain: String,
        val audioFile: String,
        val audioMs: Long,
        val wallMs: Long,
        val inferenceMs: Long,
        val rtfWall: Double,
        val rtfInference: Double,
        val firstEventMs: Long?,
        val firstFinalMs: Long?,
        val partialEvents: Int,
        val finalEvents: Int,
        val ramMb: Long?,
        val transcript: String,
        val referenceText: String,
        val wer: Double?,
        val cer: Double?,
        val error: String,
    ) {
        fun toCsvRow(): String = listOf(
            language,
            dataset,
            split,
            domain,
            audioFile,
            audioMs.toString(),
            wallMs.toString(),
            inferenceMs.toString(),
            String.format(Locale.US, "%.4f", rtfWall),
            String.format(Locale.US, "%.4f", rtfInference),
            firstEventMs?.toString().orEmpty(),
            firstFinalMs?.toString().orEmpty(),
            partialEvents.toString(),
            finalEvents.toString(),
            ramMb?.toString().orEmpty(),
            transcript.csvEscaped(),
            referenceText.csvEscaped(),
            wer?.let { String.format(Locale.US, "%.4f", it) }.orEmpty(),
            cer?.let { String.format(Locale.US, "%.4f", it) }.orEmpty(),
            error.csvEscaped(),
        ).joinToString(",")

        private fun String.csvEscaped(): String = "\"" + replace("\"", "\"\"") + "\""

        companion object {
            const val CSV_HEADER =
                "language,dataset,split,domain,audio_file,audio_ms,wall_ms,inference_ms," +
                    "rtf_wall,rtf_inference,first_event_ms,first_final_ms,partial_events," +
                    "final_events,ram_mb,transcript,reference_text,wer,cer,error"
        }
    }
}
