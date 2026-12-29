package com.example.telecom

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.telecom.Call
import android.telecom.CallAudioState
import com.example.callerid.SmartCallerIdResolver
import com.example.data.local.CallSource
import com.example.data.local.CallerIdSource
import com.example.data.preferences.PreferencesRepository
import com.example.data.repository.DialerContactsRepository
import com.example.sip.SipCoreManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class CallPhase {
    RINGING,
    DIALING,
    ACTIVE,
    HOLDING,
    DISCONNECTED
}

data class ActiveCallUiState(
    val callerName: String,
    val phoneNumber: String,
    val photoUri: String? = null,
    val isSavedContact: Boolean = true,
    val callerIdSource: CallerIdSource? = null,
    val simSlot: Int = 1,
    val phase: CallPhase = CallPhase.RINGING,
    val elapsedSeconds: Long = 0L,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isBluetoothOn: Boolean = false,
    val isKeypadVisible: Boolean = false,
    val dtmfEntered: String = "",
    val isAutoRedialArmed: Boolean = false,
    val autoRedialCountdownSec: Int = 0,
    val autoRedialAttemptsLeft: Int = 0,
    val isSwitchingSim: Boolean = false,
    val statusBanner: String? = null,
    val isPreviewMode: Boolean = false,
    val callSource: CallSource = CallSource.SIM,
    val accountId: String? = null,
    val accountLabel: String? = null
)

class ActiveCallManager(
    private val context: Context,
    private val preferencesRepository: PreferencesRepository,
    private val callerIdResolver: SmartCallerIdResolver
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _callState = MutableStateFlow<ActiveCallUiState?>(null)
    val callState: StateFlow<ActiveCallUiState?> = _callState.asStateFlow()

    @Volatile
    private var currentCall: Call? = null
    @Volatile
    private var boundService: PulseInCallService? = null
    @Volatile
    private var dialerRepoRef: DialerContactsRepository? = null

    private var timerJob: Job? = null
    private var flashlightJob: Job? = null
    private var autoRedialJob: Job? = null
    private var simSwitchJob: Job? = null
    private var bannerClearJob: Job? = null
    private var callConnectedAtMillis: Long = 0L

    fun attachDialerRepository(repo: DialerContactsRepository) {
        dialerRepoRef = repo
    }

    fun attachInCallService(service: PulseInCallService?) {
        boundService = service
    }

    fun onCallAdded(call: Call) {
        currentCall = call
        simSwitchJob?.cancel()
        val number = call.details?.handle?.schemeSpecificPart?.takeIf { it.isNotBlank() } ?: "Unknown"
        val initialPhase = mapTelecomState(call.state)
        val handle = call.details?.accountHandle
        val extras = call.details?.extras
        val isSip = handle?.id == SipConnectionService.PHONE_ACCOUNT_ID ||
            extras?.getString(SipConnectionService.EXTRA_CALL_SOURCE) == CallSource.IP_SIP.name
        val callSource = if (isSip) CallSource.IP_SIP else CallSource.SIM
        val sipAccountId = if (isSip) extras?.getLong(SipConnectionService.EXTRA_SIP_ACCOUNT_ID, -1L)?.takeIf { it > 0 }?.toString() else null
        val sipAccountLabel = if (isSip) extras?.getString(SipConnectionService.EXTRA_SIP_ACCOUNT_LABEL)?.takeIf { it.isNotBlank() } ?: "IP" else null
        val simSlot = if (isSip) {
            1
        } else {
            dialerRepoRef?.resolveSimSlotForHandle(handle)
                ?: if (handle?.id?.contains("2") == true) 2 else 1
        }

        scope.launch {
            val prefs = preferencesRepository.getSnapshot()
            val resolved = callerIdResolver.resolveNumber(number)

            _callState.value = ActiveCallUiState(
                callerName = resolved.displayName,
                phoneNumber = number,
                photoUri = resolved.photoUri,
                isSavedContact = resolved.isSavedContact,
                callerIdSource = resolved.source,
                simSlot = simSlot,
                phase = initialPhase,
                isAutoRedialArmed = prefs.autoRedialEnabled,
                autoRedialAttemptsLeft = prefs.autoRedialAttempts,
                isSwitchingSim = false,
                statusBanner = null,
                isPreviewMode = false,
                callSource = callSource,
                accountId = sipAccountId ?: if (!isSip) "sim_$simSlot" else null,
                accountLabel = sipAccountLabel ?: "SIM $simSlot"
            )

            if (initialPhase == CallPhase.RINGING && prefs.flashlightAlertOnIncoming) {
                startFlashlightAlert()
            }
            if (initialPhase == CallPhase.ACTIVE) {
                startCallTimer()
            }
        }
    }

    fun onSipCallStarted(
        accountId: Long,
        accountLabel: String,
        remoteNumber: String,
        isIncoming: Boolean,
        displayName: String?
    ) {
        simSwitchJob?.cancel()
        val initialPhase = if (isIncoming) CallPhase.RINGING else CallPhase.DIALING
        scope.launch {
            val prefs = preferencesRepository.getSnapshot()
            val resolved = callerIdResolver.resolveNumber(remoteNumber)
            _callState.value = ActiveCallUiState(
                callerName = displayName?.takeIf { it.isNotBlank() } ?: resolved.displayName,
                phoneNumber = remoteNumber,
                photoUri = resolved.photoUri,
                isSavedContact = resolved.isSavedContact,
                callerIdSource = resolved.source,
                simSlot = 1,
                phase = initialPhase,
                isAutoRedialArmed = false,
                autoRedialAttemptsLeft = 0,
                isSwitchingSim = false,
                statusBanner = null,
                isPreviewMode = false,
                callSource = CallSource.IP_SIP,
                accountId = accountId.toString(),
                accountLabel = accountLabel
            )
            if (isIncoming && prefs.flashlightAlertOnIncoming) {
                startFlashlightAlert()
            }
        }
    }

    fun onSipCallStateChanged(
        accountId: Long,
        accountLabel: String,
        remoteNumber: String,
        state: org.linphone.core.Call.State,
        message: String
    ) {
        val phase = when (state) {
            org.linphone.core.Call.State.IncomingReceived,
            org.linphone.core.Call.State.IncomingEarlyMedia -> CallPhase.RINGING
            org.linphone.core.Call.State.OutgoingInit,
            org.linphone.core.Call.State.OutgoingProgress,
            org.linphone.core.Call.State.OutgoingRinging,
            org.linphone.core.Call.State.OutgoingEarlyMedia -> CallPhase.DIALING
            org.linphone.core.Call.State.Connected,
            org.linphone.core.Call.State.StreamsRunning -> CallPhase.ACTIVE
            org.linphone.core.Call.State.Paused,
            org.linphone.core.Call.State.PausedByRemote -> CallPhase.HOLDING
            org.linphone.core.Call.State.End,
            org.linphone.core.Call.State.Error,
            org.linphone.core.Call.State.Released -> CallPhase.DISCONNECTED
            else -> return
        }

        val current = _callState.value
        if (current == null && phase != CallPhase.DISCONNECTED) {
            onSipCallStarted(accountId, accountLabel, remoteNumber, phase == CallPhase.RINGING, null)
            return
        }
        val prevPhase = current?.phase
        _callState.update {
            it?.copy(
                phase = phase,
                callSource = CallSource.IP_SIP,
                accountId = accountId.toString(),
                accountLabel = accountLabel,
                statusBanner = if (state == org.linphone.core.Call.State.Error) message.ifBlank { "Call failed" } else it.statusBanner
            )
        }

        scope.launch {
            val prefs = preferencesRepository.getSnapshot()
            when (phase) {
                CallPhase.ACTIVE -> {
                    stopFlashlightAlert()
                    callConnectedAtMillis = System.currentTimeMillis()
                    if (prevPhase != CallPhase.ACTIVE && prefs.vibrateOnConnectDisconnect) {
                        vibratePulse(60L)
                    }
                    startCallTimer()
                    SipConnectionService.markSipConnected()
                }
                CallPhase.DISCONNECTED -> {
                    stopFlashlightAlert()
                    timerJob?.cancel()
                    if (prefs.vibrateOnConnectDisconnect && prevPhase != CallPhase.DISCONNECTED) {
                        vibratePulse(110L)
                    }
                    callConnectedAtMillis = 0L
                    SipConnectionService.markSipDisconnected(reason = message.ifBlank { null })
                    if (_callState.value?.callSource == CallSource.IP_SIP) {
                        delay(if (state == org.linphone.core.Call.State.Error) 1800L else 400L)
                        if (_callState.value?.phase == CallPhase.DISCONNECTED && _callState.value?.callSource == CallSource.IP_SIP) {
                            _callState.value = null
                        }
                    }
                }
                else -> Unit
            }
        }
    }

    fun onCallStateChanged(call: Call, state: Int) {
        val phase = mapTelecomState(state)
        val prevPhase = _callState.value?.phase
        _callState.update { it?.copy(phase = phase) }

        scope.launch {
            val prefs = preferencesRepository.getSnapshot()
            when (phase) {
                CallPhase.ACTIVE -> {
                    stopFlashlightAlert()
                    callConnectedAtMillis = System.currentTimeMillis()
                    if (prevPhase != CallPhase.ACTIVE && prefs.vibrateOnConnectDisconnect) {
                        vibratePulse(60L)
                    }
                    startCallTimer()
                }
                CallPhase.RINGING -> {
                    if (prefs.flashlightAlertOnIncoming) startFlashlightAlert()
                }
                CallPhase.DISCONNECTED -> {
                    stopFlashlightAlert()
                    timerJob?.cancel()
                    if (prefs.vibrateOnConnectDisconnect) {
                        vibratePulse(110L)
                    }
                    val snapshot = _callState.value
                    val wasAnswered = callConnectedAtMillis > 0L
                    callConnectedAtMillis = 0L

                    if (snapshot != null && !wasAnswered && snapshot.isAutoRedialArmed && snapshot.autoRedialAttemptsLeft > 0) {
                        triggerAutoRedial(snapshot.phoneNumber, snapshot.simSlot, snapshot.autoRedialAttemptsLeft, prefs.autoRedialIntervalSeconds)
                    }
                }
                else -> Unit
            }
        }
    }

    fun onCallRemoved(call: Call) {
        if (currentCall == call) {
            currentCall = null
        }
        stopFlashlightAlert()
        timerJob?.cancel()
        val cur = _callState.value
        if (cur?.autoRedialCountdownSec == 0 && !cur.isSwitchingSim) {
            _callState.value = null
        }
    }

    fun onAudioStateChanged(audioState: CallAudioState) {
        _callState.update {
            it?.copy(
                isMuted = audioState.isMuted,
                isSpeakerOn = audioState.route == CallAudioState.ROUTE_SPEAKER,
                isBluetoothOn = audioState.route == CallAudioState.ROUTE_BLUETOOTH
            )
        }
    }

    fun startPreviewCall(
        incoming: Boolean,
        callerName: String = "Elena Vance",
        phoneNumber: String = "+1 (415) 890-4421",
        isSavedContact: Boolean = false,
        source: CallerIdSource? = CallerIdSource.WHATSAPP
    ) {
        stopFlashlightAlert()
        timerJob?.cancel()
        autoRedialJob?.cancel()
        _callState.value = ActiveCallUiState(
            callerName = callerName,
            phoneNumber = phoneNumber,
            photoUri = null,
            isSavedContact = isSavedContact,
            callerIdSource = source,
            simSlot = 1,
            phase = if (incoming) CallPhase.RINGING else CallPhase.ACTIVE,
            elapsedSeconds = 0L,
            isPreviewMode = true
        )
        if (!incoming) {
            startCallTimer()
        }
    }

    fun answerCall() {
        val state = _callState.value ?: return
        stopFlashlightAlert()
        if (state.isPreviewMode) {
            _callState.update { it?.copy(phase = CallPhase.ACTIVE) }
            startCallTimer()
            scope.launch {
                if (preferencesRepository.getSnapshot().vibrateOnConnectDisconnect) vibratePulse(60L)
            }
            return
        }
        if (state.callSource == CallSource.IP_SIP) {
            SipCoreManager.answerCall()
            _callState.update { it?.copy(phase = CallPhase.ACTIVE) }
            startCallTimer()
            return
        }
        currentCall?.answer(android.telecom.VideoProfile.STATE_AUDIO_ONLY)
    }

    fun declineOrEndCall() {
        val state = _callState.value ?: return
        stopFlashlightAlert()
        timerJob?.cancel()
        autoRedialJob?.cancel()
        simSwitchJob?.cancel()
        bannerClearJob?.cancel()
        if (state.isPreviewMode) {
            _callState.value = null
            return
        }
        if (state.callSource == CallSource.IP_SIP) {
            SipCoreManager.rejectOrTerminateCall()
            SipConnectionService.markSipDisconnected(android.telecom.DisconnectCause.LOCAL)
            _callState.value = null
            return
        }
        if (state.phase == CallPhase.RINGING) {
            currentCall?.reject(false, null)
        } else {
            currentCall?.disconnect()
        }
        _callState.value = null
    }

    fun toggleMute() {
        val current = _callState.value ?: return
        val next = !current.isMuted
        _callState.update { it?.copy(isMuted = next) }
        if (current.isPreviewMode) return
        if (current.callSource == CallSource.IP_SIP) {
            SipCoreManager.setMuted(next)
        } else {
            boundService?.setMuted(next)
        }
    }

    fun toggleSpeaker() {
        val current = _callState.value ?: return
        val next = !current.isSpeakerOn
        _callState.update { it?.copy(isSpeakerOn = next, isBluetoothOn = if (next) false else it.isBluetoothOn) }
        if (current.isPreviewMode) return
        if (current.callSource == CallSource.IP_SIP) {
            SipCoreManager.setSpeaker(next)
        } else {
            @Suppress("DEPRECATION")
            boundService?.setAudioRoute(
                if (next) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_EARPIECE
            )
        }
    }

    fun toggleBluetooth() {
        val current = _callState.value ?: return
        val next = !current.isBluetoothOn
        _callState.update { it?.copy(isBluetoothOn = next, isSpeakerOn = if (next) false else it.isSpeakerOn) }
        if (current.isPreviewMode) return
        if (current.callSource == CallSource.IP_SIP) {
            SipCoreManager.setBluetooth(next)
        } else {
            @Suppress("DEPRECATION")
            boundService?.setAudioRoute(
                if (next) CallAudioState.ROUTE_BLUETOOTH else CallAudioState.ROUTE_EARPIECE
            )
        }
    }

    fun toggleKeypad() {
        _callState.update { it?.copy(isKeypadVisible = !it.isKeypadVisible) }
    }

    fun sendDtmf(digit: Char) {
        val current = _callState.value ?: return
        _callState.update { it?.copy(dtmfEntered = (it.dtmfEntered + digit).takeLast(24)) }
        if (current.isPreviewMode) return
        if (current.callSource == CallSource.IP_SIP) {
            SipCoreManager.sendDtmf(digit)
        } else {
            currentCall?.playDtmfTone(digit)
            scope.launch {
                delay(160L)
                currentCall?.stopDtmfTone()
            }
        }
    }

    fun toggleAutoRedialInCall() {
        scope.launch {
            val prefs = preferencesRepository.getSnapshot()
            _callState.update { cur ->
                if (cur == null) return@update null
                val next = !cur.isAutoRedialArmed
                cur.copy(
                    isAutoRedialArmed = next,
                    autoRedialAttemptsLeft = if (next) prefs.autoRedialAttempts else 0
                )
            }
        }
    }

    fun switchSimInPreviewOrRedial() {
        val cur = _callState.value ?: return
        if (cur.callSource == CallSource.IP_SIP) {
            showTemporaryBanner("SIM switch is unavailable during an IP call")
            return
        }
        val targetSim = if (cur.simSlot == 1) 2 else 1

        if (cur.isPreviewMode) {
            vibratePulse(35L)
            _callState.update {
                it?.copy(
                    simSlot = targetSim,
                    statusBanner = "Switched to SIM $targetSim"
                )
            }
            scheduleClearStatusBanner(2200L)
            return
        }

        // Real call: verify Dual-SIM availability, then disconnect current call & immediately redial on the other SIM
        scope.launch {
            val prefs = preferencesRepository.getSnapshot()
            val hardware = dialerRepoRef?.detectSimHardware()
            val dualSimAvailable = (hardware?.isDualSimAvailable == true) || prefs.forceShowDualSimPreview
            if (!dualSimAvailable) {
                showTemporaryBanner("Only 1 SIM card detected on this device")
                return@launch
            }

            if (cur.isSwitchingSim) return@launch
            val numberToRedial = cur.phoneNumber
            val targetLabel = if (targetSim == 1) hardware?.sim1Label ?: "SIM 1" else hardware?.sim2Label ?: "SIM 2"

            vibratePulse(45L)
            timerJob?.cancel()
            autoRedialJob?.cancel()
            simSwitchJob?.cancel()

            _callState.update {
                it?.copy(
                    simSlot = targetSim,
                    phase = CallPhase.DIALING,
                    elapsedSeconds = 0L,
                    isSwitchingSim = true,
                    statusBanner = "Switching call to $targetLabel..."
                )
            }

            // Disconnect current call first so the cellular radio can place the new call on targetSim
            val existingCall = currentCall
            if (existingCall != null) {
                runCatching { existingCall.disconnect() }
            }

            simSwitchJob = scope.launch {
                delay(650L)
                val result = dialerRepoRef?.placeOutgoingCall(numberToRedial, targetSim)
                if (result == null || result.isFailure) {
                    val reason = result?.exceptionOrNull()?.message ?: "Could not redial on $targetLabel"
                    _callState.update { it?.copy(isSwitchingSim = false, statusBanner = reason) }
                    delay(2400L)
                    if (currentCall == null) {
                        _callState.value = null
                    }
                } else {
                    // Safety fallback if Telecom does not deliver onCallAdded within 6 seconds
                    delay(6000L)
                    if (_callState.value?.isSwitchingSim == true) {
                        _callState.update { it?.copy(isSwitchingSim = false, statusBanner = null) }
                        if (currentCall == null) {
                            _callState.value = null
                        }
                    }
                }
            }
        }
    }

    private fun showTemporaryBanner(message: String, durationMs: Long = 2400L) {
        _callState.update { it?.copy(statusBanner = message) }
        scheduleClearStatusBanner(durationMs)
    }

    private fun scheduleClearStatusBanner(delayMs: Long) {
        bannerClearJob?.cancel()
        bannerClearJob = scope.launch {
            delay(delayMs)
            _callState.update { it?.copy(statusBanner = null) }
        }
    }

    fun markCurrentCallerSaved() {
        _callState.update { it?.copy(isSavedContact = true, callerIdSource = null) }
    }

    private fun triggerAutoRedial(number: String, simSlot: Int, attemptsLeft: Int, intervalSec: Int) {
        autoRedialJob?.cancel()
        autoRedialJob = scope.launch {
            for (sec in intervalSec downTo 1) {
                _callState.update {
                    it?.copy(autoRedialCountdownSec = sec, autoRedialAttemptsLeft = attemptsLeft)
                }
                delay(1000L)
            }
            _callState.update { it?.copy(autoRedialCountdownSec = 0, autoRedialAttemptsLeft = attemptsLeft - 1) }
            dialerRepoRef?.placeOutgoingCall(number, simSlot)
        }
    }

    private fun startCallTimer() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (isActive) {
                delay(1000L)
                _callState.update { cur ->
                    if (cur != null && cur.phase == CallPhase.ACTIVE) {
                        cur.copy(elapsedSeconds = cur.elapsedSeconds + 1L)
                    } else {
                        cur
                    }
                }
            }
        }
    }

    private fun startFlashlightAlert() {
        flashlightJob?.cancel()
        flashlightJob = scope.launch(Dispatchers.IO) {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return@launch
            val torchCameraId = runCatching {
                cm.cameraIdList.firstOrNull { id ->
                    cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                }
            }.getOrNull() ?: return@launch

            var on = false
            try {
                while (isActive) {
                    on = !on
                    runCatching { cm.setTorchMode(torchCameraId, on) }
                    delay(320L)
                }
            } finally {
                runCatching { cm.setTorchMode(torchCameraId, false) }
            }
        }
    }

    private fun stopFlashlightAlert() {
        flashlightJob?.cancel()
        flashlightJob = null
    }

    private fun vibratePulse(durationMs: Long) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(durationMs)
            }
        }
    }

    private fun mapTelecomState(state: Int): CallPhase = when (state) {
        Call.STATE_RINGING -> CallPhase.RINGING
        Call.STATE_DIALING, Call.STATE_CONNECTING -> CallPhase.DIALING
        Call.STATE_ACTIVE -> CallPhase.ACTIVE
        Call.STATE_HOLDING -> CallPhase.HOLDING
        else -> CallPhase.DISCONNECTED
    }
}
