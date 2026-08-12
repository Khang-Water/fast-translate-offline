package com.example.translationapp.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.translationapp.databinding.ActivityDebugBinding
import com.example.translationapp.debug.DebugBus
import com.example.translationapp.feature_asr.runtime.RuntimeStats
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Full debug console: live per-turn metrics (MT in/out text + ASR/MT/TTS/TTFA/E2E latencies),
 * an aggregate summary, and a collapsible raw ASR event log. Reads everything from [DebugBus],
 * which the pipeline in [MainActivity] feeds. Read-only; no effect on the translation pipeline.
 */
class DebugActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDebugBinding
    private val adapter = DebugTurnAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDebugBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        // Edge-to-edge (targetSdk 36): pad system bars so the toolbar clears the status bar and
        // the Clear/Share bar clears the phone navigation bar instead of sitting under it.
        val baseBottomPad = binding.bottomBar.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.root.updatePadding(top = bars.top, left = bars.left, right = bars.right)
            binding.bottomBar.updatePadding(bottom = baseBottomPad + bars.bottom)
            insets
        }

        binding.rvTurns.layoutManager = LinearLayoutManager(this)
        binding.rvTurns.adapter = adapter

        binding.tvRawHeader.setOnClickListener { toggleRawLog() }
        binding.btnClear.setOnClickListener { DebugBus.clear() }
        binding.btnShare.setOnClickListener { shareReport() }

        observe()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    DebugBus.turns.collectLatest { turns ->
                        // Newest on top.
                        adapter.submitList(turns.asReversed().toList())
                        binding.tvEmpty.visibility = if (turns.isEmpty()) View.VISIBLE else View.GONE
                        renderSummary(turns)
                    }
                }
                launch {
                    DebugBus.asrEvents.collectLatest { events ->
                        binding.tvRawLog.text = events.asReversed().joinToString("\n") { rawLine(it) }
                    }
                }
                launch {
                    DebugBus.workflowEvents.collectLatest { events ->
                        renderWorkflow(events)
                    }
                }
                // Live RAM: poll ~1s while STARTED (suspends when backgrounded). PSS + native
                // heap — native arenas (ONNX/sherpa) dominate and JVM heap stats miss them.
                launch {
                    while (true) {
                        renderRam()
                        delay(1000L)
                    }
                }
            }
        }
    }

    private fun renderRam() {
        val pss = RuntimeStats.currentPssMb()
        val native = RuntimeStats.nativeHeapMb()
        binding.tvSummaryRam.text = "RAM  PSS ${pss ?: "—"} MB · native ${native ?: "—"} MB"
    }

    private fun renderSummary(turns: List<DebugBus.TurnEntry>) {
        if (turns.isEmpty()) {
            binding.tvSummaryHead.text = "lượt: 0"
            binding.tvSummaryE2e.text = "E2E  —"
            binding.tvSummaryStages.text = "avg  ASR — · MT — · TTS — · TTFA —"
            return
        }
        val last = turns.last()
        val n = turns.size
        fun avg(sel: (DebugBus.TurnEntry) -> Long): Long = turns.sumOf(sel) / n

        binding.tvSummaryHead.text = "lượt: $n    ${last.src}→${last.tgt}"
        binding.tvSummaryE2e.text = "E2E  trung bình ${avg { it.totalMs }}ms · cuối ${last.totalMs}ms"
        binding.tvSummaryStages.text =
            "avg  ASR ${avg { it.asrMs }} · MT ${avg { it.mtMs }} · " +
                "TTS ${avg { it.ttsMs }} · TTFA ${avg { it.ttfaMs }}\n" +
                "avg  ASR audio ${avg { it.asrAudioMs }}ms · " +
                "finalize ${avg { it.asrFinalizeLatencyMs }}ms"
    }

    private fun renderWorkflow(events: List<DebugBus.WorkflowEntry>) {
        if (events.isEmpty()) {
            binding.tvWorkflowHead.text = getString(com.example.translationapp.R.string.debug_workflow_events)
            binding.tvWorkflowLog.text = "—"
            return
        }
        val last = events.last()
        binding.tvWorkflowHead.text =
            "${getString(com.example.translationapp.R.string.debug_workflow_events)} · ${events.size} · last ${last.stage}"
        binding.tvWorkflowLog.text = events
            .asReversed()
            .take(12)
            .joinToString("\n") { workflowLine(it) }
    }

    private fun toggleRawLog() {
        binding.svRaw.visibility =
            if (binding.svRaw.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }

    private fun rawLine(e: DebugBus.AsrEntry): String {
        val t = "t=%.1fs".format(e.tElapsedMs / 1000.0)
        val kind = if (e.isFinal) "fin" else "part"
        val reason = e.reason?.let { " [$it]" } ?: ""
        return "$t  $kind seg${e.segmentIndex}$reason  \"${e.text}\""
    }

    private fun workflowLine(e: DebugBus.WorkflowEntry): String {
        val t = "t=%.1fs".format(e.tElapsedMs / 1000.0)
        return "$t  ${e.stage.padEnd(18)} ${e.detail}"
    }

    private fun shareReport() {
        val turns = DebugBus.turns.value
        val workflow = DebugBus.workflowEvents.value
        val asrEvents = DebugBus.asrEvents.value
        val sb = StringBuilder("=== Debug report ===\n")
        sb.append("turns: ${turns.size}\n")
        sb.append("RAM: PSS ${RuntimeStats.currentPssMb() ?: "—"} MB · native ${RuntimeStats.nativeHeapMb() ?: "—"} MB\n\n")
        sb.append("-- Workflow --\n")
        workflow.forEach { e ->
            sb.append(workflowLine(e)).append('\n')
        }
        sb.append('\n')
        sb.append("-- Raw ASR --\n")
        asrEvents.forEach { e ->
            sb.append(rawLine(e)).append('\n')
        }
        sb.append('\n')
        sb.append("-- Turns --\n")
        turns.forEach { t ->
            sb.append("#${t.index} ${t.src}->${t.tgt}  E2E=${t.totalMs}ms\n")
            sb.append("  ASR  ${t.rawSrcText}\n")
            sb.append("  MT<- ${t.srcText}\n")
            sb.append("  MT-> ${t.tgtText}\n")
            sb.append("  TTS<-${t.ttsInputText}\n")
            sb.append("  ASR=${t.asrMs} MT=${t.mtMs} TTS=${t.ttsMs} TTFA=${t.ttfaMs}\n")
            sb.append(
                "  ASR audio=${t.asrAudioMs}ms finalize=${t.asrFinalizeLatencyMs}ms rtf=" +
                    String.format(java.util.Locale.US, "%.3f", t.asrRtf) + "\n",
            )
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, sb.toString())
        }
        startActivity(Intent.createChooser(send, getString(com.example.translationapp.R.string.debug_share)))
    }
}
