package com.example.sip

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.data.local.SipAccountEntity
import com.example.data.local.SipTransport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.linphone.core.Account
import org.linphone.core.AudioDevice
import org.linphone.core.Call
import org.linphone.core.Core
import org.linphone.core.CoreListenerStub
import org.linphone.core.Factory
import org.linphone.core.Reason
import org.linphone.core.RegistrationState
import org.linphone.core.TransportType

data class SipRegistrationStatus(
    val accountId: Long,
    val label: String,
    val isConnected: Boolean,
    val stateName: String,
    val message: String = ""
)

interface SipCallBridgeListener {
    fun onIncomingSipCall(accountId: Long, accountLabel: String, remoteNumber: String, displayName: String?)
    fun onSipCallStateChanged(
        accountId: Long,
        accountLabel: String,
        remoteNumber: String,
        state: Call.State,
        message: String
    )
}

/**
 * Singleton wrapper around Linphone Core managing multi-account SIP registration,
 * live RegistrationState updates, incoming/outgoing calls, and in-call audio controls.
 */
object SipCoreManager {
    private const val TAG = "SipCoreManager"
    private const val ACCOUNT_ID_TAG_PREFIX = "pulsephone_sip_"

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var core: Core? = null

    @Volatile
    private var currentCall: Call? = null

    @Volatile
    private var bridgeListener: SipCallBridgeListener? = null

    // Maps Room SipAccountEntity.id -> Linphone Account object
    private val activeAccounts = mutableMapOf<Long, Account>()
    private val accountMeta = mutableMapOf<Long, SipAccountEntity>()

    private val _registrationStates = MutableStateFlow<Map<Long, SipRegistrationStatus>>(emptyMap())
    val registrationStates: StateFlow<Map<Long, SipRegistrationStatus>> = _registrationStates.asStateFlow()

    private val _activeSipCallAccount = MutableStateFlow<Pair<Long, String>?>(null)
    val activeSipCallAccount: StateFlow<Pair<Long, String>?> = _activeSipCallAccount.asStateFlow()

    private val _isCoreRunning = MutableStateFlow(false)
    val isCoreRunning: StateFlow<Boolean> = _isCoreRunning.asStateFlow()

    private val coreListener = object : CoreListenerStub() {
        override fun onAccountRegistrationStateChanged(
            core: Core,
            account: Account,
            state: RegistrationState,
            message: String
        ) {
            val accountId = resolveAccountId(account) ?: return
            val label = accountMeta[accountId]?.label ?: "IP"
            val connected = state == RegistrationState.Ok
            val statusText = when (state) {
                RegistrationState.Ok -> "Connected"
                RegistrationState.Progress -> "Connecting..."
                RegistrationState.Failed -> "Disconnected"
                RegistrationState.Cleared -> "Disconnected"
                RegistrationState.Refreshing -> "Connecting..."
                RegistrationState.None -> "Disconnected"
            }
            Log.d(TAG, "SIP [$label] registration -> $state ($message)")
            _registrationStates.update { map ->
                map + (
                    accountId to SipRegistrationStatus(
                        accountId = accountId,
                        label = label,
                        isConnected = connected,
                        stateName = statusText,
                        message = message
                    )
                )
            }
        }

        override fun onCallStateChanged(
            core: Core,
            call: Call,
            state: Call.State,
            message: String
        ) {
            val account = call.callLog.localAddress.let { findAccountForCall(call) }
            val accountId = account?.let { resolveAccountId(it) } ?: _activeSipCallAccount.value?.first ?: -1L
            val accountLabel = accountMeta[accountId]?.label ?: _activeSipCallAccount.value?.second ?: "IP"
            val remoteAddr = call.remoteAddress
            val remoteNumber = remoteAddr.username?.takeIf { it.isNotBlank() } ?: remoteAddr.asStringUriOnly()
            val displayName = remoteAddr.displayName?.takeIf { it.isNotBlank() }

            Log.d(TAG, "SIP call [$accountLabel] state=$state remote=$remoteNumber msg=$message")

            when (state) {
                Call.State.IncomingReceived, Call.State.IncomingEarlyMedia -> {
                    currentCall = call
                    _activeSipCallAccount.value = accountId to accountLabel
                    bridgeListener?.onIncomingSipCall(accountId, accountLabel, remoteNumber, displayName)
                }
                Call.State.OutgoingInit, Call.State.OutgoingProgress, Call.State.OutgoingRinging,
                Call.State.Connected, Call.State.StreamsRunning, Call.State.Paused -> {
                    currentCall = call
                    _activeSipCallAccount.value = accountId to accountLabel
                }
                Call.State.End, Call.State.Error, Call.State.Released -> {
                    if (currentCall == call) {
                        currentCall = null
                        _activeSipCallAccount.value = null
                    }
                }
                else -> Unit
            }

            bridgeListener?.onSipCallStateChanged(accountId, accountLabel, remoteNumber, state, message)
        }
    }

    fun initialize(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
    }

    fun setBridgeListener(listener: SipCallBridgeListener?) {
        bridgeListener = listener
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun ensureCoreStarted(): Core? {
        val ctx = appContext ?: return null
        core?.let { existing ->
            if (!_isCoreRunning.value) {
                runCatching {
                    existing.start()
                    _isCoreRunning.value = true
                }.onFailure { Log.e(TAG, "Failed to restart Linphone Core", it) }
            }
            return existing
        }

        return runCatching {
            val factory = Factory.instance()
            val created = factory.createCore(null, null, ctx)
            created.isAutoIterateEnabled = true
            created.isIpv6Enabled = false
            created.addListener(coreListener)
            created.start()
            core = created
            _isCoreRunning.value = true
            Log.i(TAG, "Linphone Core initialized and started.")
            created
        }.onFailure {
            Log.e(TAG, "Failed to initialize Linphone Core", it)
        }.getOrNull()
    }

    fun syncAccounts(sipEnabled: Boolean, accounts: List<SipAccountEntity>) {
        runOnMain {
            if (!sipEnabled || accounts.none { it.isEnabled }) {
                stopAndUnregisterAllInternal()
                // Still track disabled/unregistered rows as Disconnected in UI state
                _registrationStates.value = accounts.associate { acc ->
                    acc.id to SipRegistrationStatus(
                        accountId = acc.id,
                        label = acc.label,
                        isConnected = false,
                        stateName = "Disconnected"
                    )
                }
                return@runOnMain
            }

            val linphone = ensureCoreStarted() ?: return@runOnMain
            val enabledById = accounts.filter { it.isEnabled }.associateBy { it.id }

            // Remove accounts no longer present or disabled
            val toRemove = activeAccounts.keys.filter { it !in enabledById.keys }
            toRemove.forEach { removedId ->
                removeAccountInternal(linphone, removedId)
            }

            // Register or update enabled accounts
            accounts.forEach { entity ->
                if (!entity.isEnabled) {
                    accountMeta[entity.id] = entity
                    _registrationStates.update { map ->
                        map + (
                            entity.id to SipRegistrationStatus(
                                accountId = entity.id,
                                label = entity.label,
                                isConnected = false,
                                stateName = "Disabled"
                            )
                        )
                    }
                } else {
                    val prev = accountMeta[entity.id]
                    val alreadyRegistered = entity.id in activeAccounts
                    val configChanged = prev == null ||
                        prev.username != entity.username ||
                        prev.encryptedPassword != entity.encryptedPassword ||
                        prev.domain != entity.domain ||
                        prev.port != entity.port ||
                        prev.transport != entity.transport ||
                        prev.label != entity.label
                    if (!alreadyRegistered || configChanged) {
                        registerAccountInternal(linphone, entity)
                    }
                }
            }
        }
    }

    fun unregisterAndRemoveAccount(accountId: Long) {
        runOnMain {
            val linphone = core
            if (linphone != null) {
                removeAccountInternal(linphone, accountId)
            }
            accountMeta.remove(accountId)
            _registrationStates.update { it - accountId }
            if (activeAccounts.isEmpty() && currentCall == null) {
                stopCoreInternal()
            }
        }
    }

    fun stopAndUnregisterAll() {
        runOnMain {
            stopAndUnregisterAllInternal()
        }
    }

    private fun stopAndUnregisterAllInternal() {
        val linphone = core ?: run {
            activeAccounts.clear()
            accountMeta.clear()
            _isCoreRunning.value = false
            return
        }
        val ids = activeAccounts.keys.toList()
        ids.forEach { removeAccountInternal(linphone, it) }
        currentCall?.let { runCatching { it.terminate() } }
        currentCall = null
        _activeSipCallAccount.value = null
        stopCoreInternal()
    }

    private fun stopCoreInternal() {
        val linphone = core ?: return
        runCatching {
            if (_isCoreRunning.value) {
                linphone.stop()
                _isCoreRunning.value = false
            }
        }.onFailure { Log.e(TAG, "Error stopping Linphone Core", it) }
    }

    private fun registerAccountInternal(linphone: Core, entity: SipAccountEntity) {
        // Clean up any existing registration for this ID before re-registering
        if (entity.id in activeAccounts) {
            removeAccountInternal(linphone, entity.id)
        }
        accountMeta[entity.id] = entity

        val plainPassword = SipCredentialCrypto.decrypt(entity.encryptedPassword)
        val factory = Factory.instance()
        val transportType = when (runCatching { SipTransport.valueOf(entity.transport) }.getOrDefault(SipTransport.UDP)) {
            SipTransport.UDP -> TransportType.Udp
            SipTransport.TCP -> TransportType.Tcp
            SipTransport.TLS -> TransportType.Tls
        }
        val safePort = entity.port.takeIf { it in 1..65535 } ?: 5060
        val serverUri = "sip:${entity.domain}:$safePort"
        val identityUri = "sip:${entity.username}@${entity.domain}"

        runCatching {
            val identityAddress = factory.createAddress(identityUri)
                ?: error("Invalid SIP identity URI: $identityUri")
            identityAddress.displayName = entity.label

            val serverAddress = factory.createAddress(serverUri)
                ?: error("Invalid SIP server URI: $serverUri")
            serverAddress.transport = transportType

            val authInfo = factory.createAuthInfo(
                entity.username,
                null,
                plainPassword,
                null,
                null,
                entity.domain
            )
            linphone.addAuthInfo(authInfo)

            val params = linphone.createAccountParams().apply {
                this.identityAddress = identityAddress
                this.serverAddress = serverAddress
                this.isRegisterEnabled = true
                this.idkey = "$ACCOUNT_ID_TAG_PREFIX${entity.id}"
            }

            val account = linphone.createAccount(params)
            linphone.addAccount(account)
            if (linphone.defaultAccount == null) {
                linphone.defaultAccount = account
            }
            activeAccounts[entity.id] = account
            _registrationStates.update { map ->
                map + (
                    entity.id to SipRegistrationStatus(
                        accountId = entity.id,
                        label = entity.label,
                        isConnected = false,
                        stateName = "Connecting..."
                    )
                )
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed to register SIP account ${entity.label}", err)
            _registrationStates.update { map ->
                map + (
                    entity.id to SipRegistrationStatus(
                        accountId = entity.id,
                        label = entity.label,
                        isConnected = false,
                        stateName = "Disconnected",
                        message = err.message.orEmpty()
                    )
                )
            }
        }
    }

    private fun removeAccountInternal(linphone: Core, accountId: Long) {
        val account = activeAccounts.remove(accountId) ?: return
        runCatching {
            val params = account.params.clone()
            params.isRegisterEnabled = false
            account.params = params
            linphone.removeAccount(account)
        }.onFailure { Log.w(TAG, "Error removing SIP account $accountId", it) }
        val meta = accountMeta[accountId]
        if (meta != null) {
            runCatching {
                linphone.authInfoList
                    .firstOrNull { it.username == meta.username && it.domain == meta.domain }
                    ?.let { linphone.removeAuthInfo(it) }
            }
        }
    }

    fun isAccountConnected(accountId: Long): Boolean {
        return _registrationStates.value[accountId]?.isConnected == true
    }

    fun placeOutgoingCall(rawTarget: String, accountId: Long): Result<String> {
        val target = rawTarget.trim()
        if (target.isBlank()) return Result.failure(IllegalArgumentException("Enter a phone number first."))
        val meta = accountMeta[accountId]
            ?: return Result.failure(IllegalStateException("SIP account not found."))
        val connected = isAccountConnected(accountId)
        if (!connected) {
            return Result.failure(IllegalStateException("${meta.label} is currently disconnected"))
        }
        val linphone = ensureCoreStarted()
            ?: return Result.failure(IllegalStateException("SIP engine is not ready."))
        val account = activeAccounts[accountId]
            ?: return Result.failure(IllegalStateException("${meta.label} is currently disconnected"))

        return runCatching {
            val sipUri = if (target.startsWith("sip:", ignoreCase = true)) {
                target
            } else {
                val cleaned = target.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
                "sip:$cleaned@${meta.domain}"
            }
            val remoteAddress = Factory.instance().createAddress(sipUri)
                ?: error("Invalid SIP address: $sipUri")

            linphone.defaultAccount = account
            val callParams = linphone.createCallParams(null)
                ?: error("Could not create call parameters.")
            callParams.account = account
            callParams.isVideoEnabled = false

            val call = linphone.inviteAddressWithParams(remoteAddress, callParams)
                ?: error("Failed to start SIP call on ${meta.label}")
            currentCall = call
            _activeSipCallAccount.value = accountId to meta.label
            "Calling $target on ${meta.label}"
        }
    }

    fun answerCall() {
        runOnMain {
            runCatching { currentCall?.accept() }
                .onFailure { Log.e(TAG, "Error answering SIP call", it) }
        }
    }

    fun rejectOrTerminateCall() {
        runOnMain {
            val call = currentCall ?: return@runOnMain
            runCatching {
                when (call.state) {
                    Call.State.IncomingReceived, Call.State.IncomingEarlyMedia -> {
                        call.decline(Reason.Declined)
                    }
                    else -> {
                        call.terminate()
                    }
                }
            }.onFailure { Log.e(TAG, "Error ending SIP call", it) }
        }
    }

    fun setMuted(muted: Boolean) {
        runOnMain {
            runCatching {
                core?.isMicEnabled = !muted
            }.onFailure { Log.e(TAG, "Error setting SIP mute=$muted", it) }
        }
    }

    fun setSpeaker(enabled: Boolean) {
        runOnMain {
            val linphone = core ?: return@runOnMain
            runCatching {
                val desiredType = if (enabled) AudioDevice.Type.Speaker else AudioDevice.Type.Earpiece
                val device = linphone.audioDevices.firstOrNull { it.type == desiredType }
                if (device != null) {
                    currentCall?.outputAudioDevice = device
                    linphone.outputAudioDevice = device
                }
            }.onFailure { Log.e(TAG, "Error setting SIP speaker=$enabled", it) }
        }
    }

    fun setBluetooth(enabled: Boolean) {
        runOnMain {
            val linphone = core ?: return@runOnMain
            runCatching {
                val desiredType = if (enabled) AudioDevice.Type.Bluetooth else AudioDevice.Type.Earpiece
                val device = linphone.audioDevices.firstOrNull { it.type == desiredType }
                if (device != null) {
                    currentCall?.outputAudioDevice = device
                    linphone.outputAudioDevice = device
                }
            }.onFailure { Log.e(TAG, "Error setting SIP bluetooth=$enabled", it) }
        }
    }

    fun sendDtmf(digit: Char) {
        runOnMain {
            runCatching { currentCall?.sendDtmf(digit) }
        }
    }

    private fun resolveAccountId(account: Account): Long? {
        activeAccounts.entries.firstOrNull { it.value == account }?.let { return it.key }
        val key = account.params.idkey ?: return null
        return key.removePrefix(ACCOUNT_ID_TAG_PREFIX).toLongOrNull()
    }

    private fun findAccountForCall(call: Call): Account? {
        val local = call.callLog.localAddress
        return activeAccounts.values.firstOrNull { acc ->
            val id = acc.params.identityAddress
            id?.username == local.username && id?.domain == local.domain
        } ?: core?.defaultAccount
    }
}
