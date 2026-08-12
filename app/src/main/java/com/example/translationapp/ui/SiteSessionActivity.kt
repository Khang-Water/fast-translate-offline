package com.example.translationapp.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.translationapp.R
import com.example.translationapp.audio.AudioRecorder
import com.example.translationapp.databinding.ActivitySiteSessionBinding
import com.example.translationapp.engine.Lang
import com.example.translationapp.feature_asr.AsrRegistry
import com.example.translationapp.feature_asr.streaming.StreamingAsrSession
import com.example.translationapp.feature_asr.streaming.StreamingTranscriptCache
import com.example.translationapp.site.PendingSiteConnection
import com.example.translationapp.site.SiteRole
import com.example.translationapp.site.SiteSessionService
import com.example.translationapp.site.SiteUiState
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SiteSessionActivity : AppCompatActivity() {
    private lateinit var binding: ActivitySiteSessionBinding
    private val recorder by lazy { AudioRecorder(applicationContext) }
    private val asrRegistry by lazy { AsrRegistry(applicationContext) }
    private var service: SiteSessionService? = null
    private var bound = false
    private var stateJob: Job? = null
    private var captureJob: Job? = null
    private var captureWarmUpJob: Job? = null
    private var activeAsrSession: StreamingAsrSession? = null
    private var pttPressed = false
    private var localLang = Lang.VI
    private var captureModelsReady = false
    private var warmedCaptureLang: Lang? = null
    private var captureModelError: String? = null
    private var displayName = Build.MODEL.take(24)
    private var pendingPermissionAction: (() -> Unit)? = null
    private val shownAuthentication = mutableSetOf<String>()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        if (requiredPermissions().all(::hasPermission)) pendingPermissionAction?.invoke()
        else toast(getString(R.string.site_permission_required))
        pendingPermissionAction = null
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = (binder as SiteSessionService.LocalBinder).service
            bound = true
            observeService()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            bound = false
            service = null
            stateJob?.cancel()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySiteSessionBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.toolbar.setNavigationOnClickListener { finish() }
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(top = bars.top, bottom = bars.bottom, left = bars.left, right = bars.right)
            insets
        }

        localLang = loadLocalLanguage()
        updateLanguageButtons()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        binding.btnJoinSession.setOnClickListener { showSetupDialog(host = false) }
        binding.btnHostSession.setOnClickListener { showSetupDialog(host = true) }
        binding.btnSessionDetails.setOnClickListener { showSessionDetails() }
        binding.btnSafety.setOnClickListener { showSafetyActions() }
        binding.btnStop.setOnClickListener { service?.stopSession() }
        binding.btnPtt.setOnTouchListener { view, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    pttPressed = true
                    view.performClick()
                    beginPttIfAllowed()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    pttPressed = false
                    if (captureJob?.isActive == true) {
                        recorder.requestStop()
                    } else {
                        service?.cancelFloorRequest()
                        val state = service?.state?.value
                        if (state?.activeFloor?.holderId == state?.localDeviceId) service?.releaseFloor()
                    }
                    binding.btnPtt.setText(R.string.site_hold_to_talk)
                    true
                }
                else -> false
            }
        }
        binding.btnAcknowledge.setOnClickListener { service?.acknowledgeSafety() }
    }

    override fun onStart() {
        super.onStart()
        bindService(Intent(this, SiteSessionService::class.java), connection, Context.BIND_AUTO_CREATE)
    }

    override fun onStop() {
        if (bound) unbindService(connection)
        bound = false
        service = null
        stateJob?.cancel()
        super.onStop()
    }

    private fun observeService() {
        stateJob?.cancel()
        val sessionService = service ?: return
        stateJob = lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                sessionService.state.collect { render(it) }
            }
        }
    }

    private fun render(state: SiteUiState) {
        val connected = when (state.role) {
            SiteRole.HOST -> state.sessionId.isNotBlank()
            SiteRole.WORKER -> state.sessionId.isNotBlank() && state.peers.any { it.connected }
            SiteRole.NONE -> false
        }
        val searching = state.role == SiteRole.WORKER && !connected
        if (state.role == SiteRole.NONE && captureJob?.isActive == true) {
            pttPressed = false
            recorder.requestStop()
        }
        binding.setupContent.visibility = if (state.role == SiteRole.NONE || searching) View.VISIBLE else View.GONE
        binding.welcomeActions.visibility = if (state.role == SiteRole.NONE) View.VISIBLE else View.GONE
        binding.nearbySection.visibility = if (searching) View.VISIBLE else View.GONE
        binding.sessionContent.visibility = if (connected) View.VISIBLE else View.GONE
        binding.btnStop.visibility = if (state.role == SiteRole.NONE) View.GONE else View.VISIBLE
        binding.tvSetupTitle.setText(if (searching) R.string.site_choose_session else R.string.site_join_heading)
        binding.tvSetupDescription.setText(
            if (searching) R.string.site_choose_session_description else R.string.site_join_description
        )
        binding.tvNearbyHint.setText(
            if (state.discoveredSessions.isEmpty()) R.string.site_searching_hint
            else R.string.site_tap_session_hint
        )
        binding.statusDot.setBackgroundResource(
            if (connected) R.drawable.bg_status_dot_connected else R.drawable.bg_status_dot
        )
        binding.tvConnectionTitle.setText(
            when {
                state.role == SiteRole.HOST -> R.string.site_hosting_title
                connected -> R.string.site_connected_title
                searching -> R.string.site_searching_title
                else -> R.string.site_not_connected_title
            }
        )
        binding.tvStatus.text = when {
            state.error != null -> state.error
            captureModelError != null -> captureModelError
            connected && (!state.modelsReady || !captureModelsReady) -> getString(R.string.site_models_warming)
            else -> statusText(state.status)
        }
        if (state.role != SiteRole.NONE) {
            localLang = state.localTargetLang
            if (captureModelError == null) warmUpLocalCapture(localLang)
        }
        updateLanguageButtons()
        binding.tvTranscript.text = state.latestTranscript
        binding.tvTranslation.text = state.latestTranslation
        val connectedPeers = state.peers.count { it.connected }
        binding.btnSessionDetails.text = when {
            state.role == SiteRole.HOST && state.floorRequests.isNotEmpty() ->
                getString(R.string.site_floor_request_count, state.floorRequests.size)
            state.role == SiteRole.HOST -> getString(R.string.site_participant_count, connectedPeers)
            else -> getString(R.string.site_session_info)
        }
        binding.btnSafety.visibility = if (state.role == SiteRole.HOST) View.VISIBLE else View.GONE
        val ownsFloor = state.activeFloor?.isActive() == true && state.activeFloor.holderId == state.localDeviceId
        val ready = state.modelsReady && captureModelsReady
        binding.btnPtt.isEnabled = connected && ready
        binding.btnPtt.setText(
            when {
                !ready -> R.string.site_models_warming_short
                ownsFloor -> R.string.site_hold_to_talk
                state.floorRequestPending -> R.string.site_smart_lock_waiting
                state.activeFloor?.isActive() == true -> R.string.site_smart_lock_queue
                else -> R.string.site_smart_lock_hold
            }
        )
        binding.tvTalkHint.setText(
            when {
                !ready -> R.string.site_models_warming
                ownsFloor -> R.string.site_floor_granted_hint
                state.floorRequestPending -> R.string.site_smart_lock_wait_hint
                state.activeFloor != null -> R.string.site_floor_busy_hint
                else -> R.string.site_smart_lock_hint
            }
        )
        if (pttPressed && connected && ready && captureJob?.isActive != true) {
            beginPttIfAllowed()
        } else if (ownsFloor && !pttPressed && captureJob?.isActive != true) {
            service?.releaseFloor()
        }

        binding.sessionList.removeAllViews()
        state.discoveredSessions.forEach { discovered ->
            binding.sessionList.addView(actionButton(discovered.endpointName) {
                service?.connect(discovered.endpointId)
            })
        }

        state.pendingConnections.forEach(::showAuthentication)
        val alert = state.safetyAlert
        binding.safetyAlertPanel.visibility = if (alert == null) View.GONE else View.VISIBLE
        binding.tvSafetyAlert.text = alert?.displayText.orEmpty()
    }

    private fun showAuthentication(pending: PendingSiteConnection) {
        if (!shownAuthentication.add(pending.endpointId)) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.site_auth_title)
            .setMessage(getString(R.string.site_auth_message, pending.authenticationDigits, pending.endpointName))
            .setPositiveButton(android.R.string.ok) { _, _ -> service?.approveConnection(pending.endpointId, true) }
            .setNegativeButton(android.R.string.cancel) { _, _ -> service?.approveConnection(pending.endpointId, false) }
            .setOnDismissListener { shownAuthentication.remove(pending.endpointId) }
            .show()
    }

    private fun showSetupDialog(host: Boolean) {
        val content = layoutInflater.inflate(R.layout.dialog_site_setup, null)
        val nameInput = content.findViewById<TextInputEditText>(R.id.etDialogDisplayName)
        val sessionInput = content.findViewById<TextInputEditText>(R.id.etDialogSessionName)
        val sessionNameLayout = content.findViewById<TextInputLayout>(R.id.sessionNameInput)
        val languageButton = content.findViewById<MaterialButton>(R.id.btnDialogTargetLang)
        var selectedLanguage = localLang

        nameInput.setText(displayName)
        sessionNameLayout.visibility = if (host) View.VISIBLE else View.GONE
        renderLanguageButton(languageButton, selectedLanguage, R.string.site_my_language_button)
        languageButton.setOnClickListener {
            showLanguagePicker(R.string.site_choose_my_language, selectedLanguage) { selected ->
                selectedLanguage = selected
                renderLanguageButton(languageButton, selected, R.string.site_my_language_button)
            }
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(if (host) R.string.site_create_dialog_title else R.string.site_join_dialog_title)
            .setView(content)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(if (host) R.string.site_host_action else R.string.site_start_search) { _, _ ->
                displayName = nameInput.text?.toString()?.trim().orEmpty().ifBlank { Build.MODEL.take(24) }
                localLang = selectedLanguage
                saveLocalLanguage(localLang)
                updateLanguageButtons()
                withPermissions {
                    warmUpLocalCapture(localLang)
                    SiteSessionService.start(this)
                    if (host) {
                        service?.startHost(
                            sessionInput.text?.toString().orEmpty(),
                            displayName,
                            localLang,
                        )
                    } else {
                        service?.startWorker(displayName, localLang)
                    }
                }
            }
            .show()
    }

    private fun showLanguagePicker(titleRes: Int, selected: Lang, onSelected: (Lang) -> Unit) {
        val languages = Lang.entries
        MaterialAlertDialogBuilder(this)
            .setTitle(titleRes)
            .setSingleChoiceItems(
                languages.map(::flagLabel).toTypedArray(),
                languages.indexOf(selected),
            ) { dialog, which ->
                onSelected(languages[which])
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun updateLanguageButtons() {
        renderLanguageButton(binding.btnTargetLang, localLang)
    }

    private fun renderLanguageButton(button: MaterialButton, lang: Lang, labelRes: Int? = null) {
        button.text = labelRes?.let { getString(it, languageLabel(lang)) } ?: languageLabel(lang)
        button.icon = ContextCompat.getDrawable(this, flagDrawable(lang))
        button.iconTint = null
        button.contentDescription = button.text
    }

    private fun showSessionDetails() {
        val state = service?.state?.value ?: return
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), 0)
        }
        content.addView(detailText(
            state.sessionName.ifBlank { getString(R.string.site_title) },
            bold = true,
        ))
        content.addView(detailText(
            getString(
                if (state.role == SiteRole.HOST) R.string.site_role_host else R.string.site_role_worker,
            ),
        ))

        content.addView(detailText(getString(R.string.site_participants), bold = true, topMargin = 18))
        if (state.peers.isEmpty()) {
            content.addView(detailText(getString(R.string.site_no_participants)))
        } else {
            state.peers.forEach { peer ->
                val connection = getString(
                    if (peer.connected) R.string.site_peer_connected else R.string.site_peer_disconnected
                )
                val headset = getString(
                    if (peer.headsetConnected) R.string.site_headset_ready else R.string.site_headset_missing
                )
                content.addView(detailText(
                    "${peer.displayName} · ${languageLabel(peer.targetLang)}\n$connection · $headset",
                    topMargin = 8,
                ))
            }
        }

        if (state.role == SiteRole.HOST && state.floorRequests.isNotEmpty()) {
            content.addView(detailText(getString(R.string.site_floor_requests), bold = true, topMargin = 18))
            state.floorRequests.forEach { request ->
                content.addView(detailText(
                    getString(R.string.site_waiting_floor_entry, request.displayName, languageLabel(request.sourceLang)),
                    topMargin = 8,
                ))
            }
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.site_session_info)
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun showSafetyActions() {
        val phrases = service?.approvedSafetyPhrases().orEmpty()
        if (phrases.isEmpty()) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.site_safety_actions)
                .setMessage(R.string.site_safety_unapproved)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), 0)
        }
        content.addView(detailText(getString(R.string.site_safety_hold_hint)))
        lateinit var dialog: androidx.appcompat.app.AlertDialog
        phrases.forEach { phrase ->
            val button = actionButton(phrase.textByLanguage[localLang] ?: phrase.id) {}
            var armed: Runnable? = null
            button.setOnTouchListener { view, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        val send = Runnable {
                            service?.sendSafety(phrase.id)
                            view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                            dialog.dismiss()
                        }
                        armed = send
                        view.postDelayed(send, 1_000)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        armed?.let(view::removeCallbacks)
                        armed = null
                        view.performClick()
                        true
                    }
                    else -> false
                }
            }
            content.addView(button)
        }
        dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.site_safety_actions)
            .setView(ScrollView(this).apply { addView(content) })
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.show()
    }

    private fun detailText(text: String, bold: Boolean = false, topMargin: Int = 0) = TextView(this).apply {
        this.text = text
        setTextColor(ContextCompat.getColor(this@SiteSessionActivity, R.color.text_primary))
        textSize = if (bold) 15f else 14f
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { this.topMargin = dp(topMargin) }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun warmUpLocalCapture(lang: Lang) {
        if (warmedCaptureLang == lang || captureWarmUpJob?.isActive == true) return
        captureModelsReady = false
        captureModelError = null
        captureWarmUpJob = lifecycleScope.launch(Dispatchers.IO) {
            PREVIOUS_CAPTURE_CLEANUP?.join()
            currentCoroutineContext().ensureActive()
            runCatching {
                asrRegistry.releaseExcept(setOf(lang))
                asrRegistry.warmUp(lang)
                check(asrRegistry.isWarmedUp(lang)) { "ASR $lang did not become ready" }
                if (ContextCompat.checkSelfPermission(
                        this@SiteSessionActivity,
                        Manifest.permission.RECORD_AUDIO,
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    recorder.prepare()
                }
            }.onSuccess {
                warmedCaptureLang = lang
                captureModelsReady = true
                captureModelError = null
            }.onFailure { error ->
                if (error is CancellationException) throw error
                Log.e("SiteSession", "ASR warm-up failed for $lang", error)
                warmedCaptureLang = null
                captureModelsReady = false
                captureModelError = getString(R.string.site_asr_warmup_failed)
            }
            withContext(Dispatchers.Main) {
                captureWarmUpJob = null
                service?.state?.value?.let(::render)
                if (!captureModelsReady) {
                    MaterialAlertDialogBuilder(this@SiteSessionActivity)
                        .setTitle(R.string.model_load_failed_title)
                        .setMessage(R.string.site_asr_warmup_failed)
                        .setPositiveButton(R.string.retry) { _, _ -> warmUpLocalCapture(lang) }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            }
        }
    }

    private fun beginPttIfAllowed() {
        val sessionService = service ?: return
        val state = sessionService.state.value
        if (state.role == SiteRole.NONE) return toast(getString(R.string.site_not_connected))
        if (!state.modelsReady || !captureModelsReady) {
            toast(captureModelError ?: state.error ?: getString(R.string.site_models_warming))
            return
        }
        if (state.activeFloor?.holderId != state.localDeviceId || state.activeFloor?.isActive() != true) {
            sessionService.requestFloor(localLang)
            return
        }
        withPermissions { if (pttPressed) startCapture() }
    }

    private fun startCapture() {
        if (captureJob?.isActive == true) return
        binding.btnPtt.setText(R.string.site_ptt_recording)
        binding.btnPtt.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        val lang = localLang
        val sessionService = service ?: return
        val floor = sessionService.state.value.activeFloor ?: return
        recorder.arm()
        captureJob = lifecycleScope.launch(Dispatchers.IO) {
            // ponytail: mỗi lượt nói bị giới hạn bởi lease 30 giây; thêm heartbeat khi cần lượt dài hơn.
            val leaseStopJob = launch {
                val remainingMs = floor.expiresAtMs - System.currentTimeMillis() - FLOOR_STOP_MARGIN_MS
                kotlinx.coroutines.delay(remainingMs.coerceAtLeast(0L))
                recorder.requestStop()
            }
            asrRegistry.releaseExcept(setOf(lang))
            val cache = StreamingTranscriptCache(File(cacheDir, "site_asr"), "${System.currentTimeMillis()}.log")
            val asr = StreamingAsrSession(lang, asrRegistry, cache, onEvent = { event ->
                runOnUiThread { binding.tvTranscript.text = event.text }
            })
            activeAsrSession = asr
            try {
                asr.prepare()
                recorder.start()
                recorder.readUntilStopped(
                    onChunk = { chunk -> asr.acceptPcm(chunk, recorder.sampleRate) },
                    collectFinalAudio = false,
                )
                val result = asr.finish()
                if (result.text.isNotBlank()) sessionService.sendUtterance(lang, result.text)
            } catch (error: Throwable) {
                withContext(Dispatchers.Main) { toast(error.message ?: "ASR failed") }
            } finally {
                leaseStopJob.cancel()
                activeAsrSession = null
                sessionService.releaseFloor(floor.leaseId)
                withContext(Dispatchers.Main) {
                    binding.btnPtt.setText(R.string.site_hold_to_talk)
                }
            }
        }
    }

    private fun withPermissions(action: () -> Unit) {
        val missing = requiredPermissions().filterNot(::hasPermission).toMutableList()
        if (
            Build.VERSION.SDK_INT >= 33 &&
            !hasPermission(Manifest.permission.POST_NOTIFICATIONS) &&
            !getPreferences(MODE_PRIVATE).getBoolean(NOTIFICATION_PERMISSION_ASKED, false)
        ) {
            missing += Manifest.permission.POST_NOTIFICATIONS
            getPreferences(MODE_PRIVATE).edit().putBoolean(NOTIFICATION_PERMISSION_ASKED, true).apply()
        }
        if (missing.isEmpty()) action()
        else {
            pendingPermissionAction = action
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun requiredPermissions(): List<String> = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) {
            add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
        if (Build.VERSION.SDK_INT >= 31) {
            add(Manifest.permission.BLUETOOTH_ADVERTISE)
            add(Manifest.permission.BLUETOOTH_CONNECT)
            add(Manifest.permission.BLUETOOTH_SCAN)
            if (Build.VERSION.SDK_INT == 31) {
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        } else if (Build.VERSION.SDK_INT >= 29) {
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
        } else {
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun loadLocalLanguage(): Lang = runCatching {
        enumValueOf<Lang>(getSharedPreferences(SITE_PREFS, MODE_PRIVATE).getString(LOCAL_LANG_KEY, null).orEmpty())
    }.getOrDefault(Lang.VI)

    private fun saveLocalLanguage(lang: Lang) {
        getSharedPreferences(SITE_PREFS, MODE_PRIVATE).edit().putString(LOCAL_LANG_KEY, lang.name).apply()
    }

    private fun languageLabel(lang: Lang): String = when (lang) {
        Lang.VI -> "Tiếng Việt"
        Lang.EN -> "English"
        Lang.ZH -> "中文"
    }

    private fun flagDrawable(lang: Lang): Int = when (lang) {
        Lang.VI -> R.drawable.flag_vi
        Lang.EN -> R.drawable.flag_en
        Lang.ZH -> R.drawable.flag_zh
    }

    private fun flagLabel(lang: Lang): String = when (lang) {
        Lang.VI -> "🇻🇳  Tiếng Việt"
        Lang.EN -> "🇺🇸  English"
        Lang.ZH -> "🇨🇳  中文"
    }

    private fun statusText(status: String): String = when {
        status == "Idle" || status == "Ready" || status == "Floor available" ->
            getString(R.string.site_status_ready)
        status.startsWith("Starting host") || status.startsWith("Hosting") ->
            getString(R.string.site_status_hosting)
        status.startsWith("Searching") -> getString(R.string.site_searching_hint)
        status.startsWith("Authenticating") -> getString(R.string.site_status_authenticating)
        status.startsWith("Connected") -> getString(R.string.site_status_connected)
        status == "Floor requested" -> getString(R.string.site_floor_waiting)
        status == "Floor granted" -> getString(R.string.site_floor_granted_hint)
        status == "Another worker has floor" -> getString(R.string.site_floor_busy_hint)
        status == "Playing" -> getString(R.string.site_status_playing)
        status == "Sent" -> getString(R.string.site_status_sent)
        status.startsWith("Reconnecting") -> getString(R.string.site_status_reconnecting)
        else -> status
    }

    private fun actionButton(text: String, action: () -> Unit) = MaterialButton(this).apply {
        this.text = text
        isAllCaps = false
        contentDescription = text
        minHeight = resources.getDimensionPixelSize(R.dimen.site_action_height)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = resources.getDimensionPixelSize(R.dimen.site_action_gap) }
        setOnClickListener { action() }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private companion object {
        const val FLOOR_STOP_MARGIN_MS = 2_000L
        const val SITE_PREFS = "site"
        const val LOCAL_LANG_KEY = "local_lang"
        const val NOTIFICATION_PERMISSION_ASKED = "notification_permission_asked"
        private val CAPTURE_CLEANUP_SCOPE = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        @Volatile private var PREVIOUS_CAPTURE_CLEANUP: Job? = null
    }

    override fun onDestroy() {
        recorder.requestStop()
        val activeWarmUp = captureWarmUpJob
        val activeCapture = captureJob
        activeWarmUp?.cancel()
        activeCapture?.cancel()
        val session = activeAsrSession
        val cleanup = CAPTURE_CLEANUP_SCOPE.launch {
            activeWarmUp?.join()
            activeCapture?.join()
            session?.release()
            asrRegistry.release()
            recorder.release()
        }
        PREVIOUS_CAPTURE_CLEANUP = cleanup
        cleanup.invokeOnCompletion {
            if (PREVIOUS_CAPTURE_CLEANUP === cleanup) PREVIOUS_CAPTURE_CLEANUP = null
        }
        super.onDestroy()
    }
}
