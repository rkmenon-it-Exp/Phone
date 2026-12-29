package com.example.telecom

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.util.Log
import com.example.PulsePhoneApplication
import com.example.sip.SipCoreManager

/**
 * Self-managed Android Telecom ConnectionService for Linphone SIP / IP calls.
 * Allows PulseInCallService (with INCLUDE_SELF_MANAGED_CALLS) and InCallScreen to render
 * SIP calls inside the unified native calling UI.
 */
class SipConnectionService : ConnectionService() {

    override fun onCreateIncomingConnection(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?
    ): Connection {
        val extras = request?.extras ?: Bundle()
        val accountId = extras.getLong(EXTRA_SIP_ACCOUNT_ID, -1L)
        val accountLabel = extras.getString(EXTRA_SIP_ACCOUNT_LABEL, "IP")
        val remoteNumber = extras.getString(EXTRA_SIP_REMOTE_NUMBER)
            ?: request?.address?.schemeSpecificPart
            ?: "Unknown"
        val displayName = extras.getString(EXTRA_SIP_DISPLAY_NAME)

        val connection = SipConnection(
            accountId = accountId,
            accountLabel = accountLabel,
            remoteNumber = remoteNumber,
            isIncoming = true
        ).apply {
            setAddress(Uri.fromParts("sip", remoteNumber, null), TelecomManager.PRESENTATION_ALLOWED)
            if (!displayName.isNullOrBlank()) {
                setCallerDisplayName(displayName, TelecomManager.PRESENTATION_ALLOWED)
            }
            setExtras(
                Bundle().apply {
                    putString(EXTRA_CALL_SOURCE, "IP_SIP")
                    putLong(EXTRA_SIP_ACCOUNT_ID, accountId)
                    putString(EXTRA_SIP_ACCOUNT_LABEL, accountLabel)
                }
            )
            setRinging()
        }
        activeConnection = connection
        return connection
    }

    override fun onCreateIncomingConnectionFailed(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?
    ) {
        Log.w(TAG, "Incoming SIP Telecom connection failed.")
        super.onCreateIncomingConnectionFailed(connectionManagerPhoneAccount, request)
    }

    override fun onCreateOutgoingConnection(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?
    ): Connection {
        val extras = request?.extras ?: Bundle()
        val accountId = extras.getLong(EXTRA_SIP_ACCOUNT_ID, -1L)
        val accountLabel = extras.getString(EXTRA_SIP_ACCOUNT_LABEL, "IP")
        val remoteNumber = extras.getString(EXTRA_SIP_REMOTE_NUMBER)
            ?: request?.address?.schemeSpecificPart
            ?: ""

        val connection = SipConnection(
            accountId = accountId,
            accountLabel = accountLabel,
            remoteNumber = remoteNumber,
            isIncoming = false
        ).apply {
            setAddress(Uri.fromParts("sip", remoteNumber, null), TelecomManager.PRESENTATION_ALLOWED)
            setExtras(
                Bundle().apply {
                    putString(EXTRA_CALL_SOURCE, "IP_SIP")
                    putLong(EXTRA_SIP_ACCOUNT_ID, accountId)
                    putString(EXTRA_SIP_ACCOUNT_LABEL, accountLabel)
                }
            )
            setDialing()
        }
        activeConnection = connection

        val result = SipCoreManager.placeOutgoingCall(remoteNumber, accountId)
        if (result.isFailure) {
            val reason = result.exceptionOrNull()?.message ?: "SIP call failed"
            connection.setDisconnected(DisconnectCause(DisconnectCause.ERROR, reason))
            connection.destroy()
            activeConnection = null
        } else {
            // Also notify unified ActiveCallManager in case Telecom delays binding InCallService for self-managed calls
            (applicationContext as? PulsePhoneApplication)?.container?.activeCallManager?.onSipCallStarted(
                accountId = accountId,
                accountLabel = accountLabel,
                remoteNumber = remoteNumber,
                isIncoming = false,
                displayName = null
            )
        }
        return connection
    }

    override fun onCreateOutgoingConnectionFailed(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?
    ) {
        Log.w(TAG, "Outgoing SIP Telecom connection failed.")
        super.onCreateOutgoingConnectionFailed(connectionManagerPhoneAccount, request)
    }

    inner class SipConnection(
        val accountId: Long,
        val accountLabel: String,
        val remoteNumber: String,
        val isIncoming: Boolean
    ) : Connection() {

        init {
            connectionProperties = PROPERTY_SELF_MANAGED
            audioModeIsVoip = true
        }

        override fun onAnswer() {
            onAnswer(VideoProfile.STATE_AUDIO_ONLY)
        }

        override fun onAnswer(videoState: Int) {
            setActive()
            SipCoreManager.answerCall()
        }

        override fun onReject() {
            SipCoreManager.rejectOrTerminateCall()
            setDisconnected(DisconnectCause(DisconnectCause.REJECTED))
            destroy()
            clearIfActive(this)
        }

        override fun onDisconnect() {
            SipCoreManager.rejectOrTerminateCall()
            setDisconnected(DisconnectCause(DisconnectCause.LOCAL))
            destroy()
            clearIfActive(this)
        }

        override fun onAbort() {
            SipCoreManager.rejectOrTerminateCall()
            setDisconnected(DisconnectCause(DisconnectCause.CANCELED))
            destroy()
            clearIfActive(this)
        }

        override fun onPlayDtmfTone(c: Char) {
            SipCoreManager.sendDtmf(c)
        }

        override fun onCallAudioStateChanged(state: android.telecom.CallAudioState?) {
            if (state != null) {
                SipCoreManager.setMuted(state.isMuted)
                when (state.route) {
                    android.telecom.CallAudioState.ROUTE_SPEAKER -> SipCoreManager.setSpeaker(true)
                    android.telecom.CallAudioState.ROUTE_BLUETOOTH -> SipCoreManager.setBluetooth(true)
                    else -> SipCoreManager.setSpeaker(false)
                }
            }
        }
    }

    companion object {
        private const val TAG = "SipConnectionService"
        const val PHONE_ACCOUNT_ID = "pulsephone_sip_self_managed_account"
        const val EXTRA_CALL_SOURCE = "pulsephone_call_source"
        const val EXTRA_SIP_ACCOUNT_ID = "pulsephone_sip_account_id"
        const val EXTRA_SIP_ACCOUNT_LABEL = "pulsephone_sip_account_label"
        const val EXTRA_SIP_REMOTE_NUMBER = "pulsephone_sip_remote_number"
        const val EXTRA_SIP_DISPLAY_NAME = "pulsephone_sip_display_name"

        @Volatile
        private var activeConnection: SipConnection? = null

        private fun clearIfActive(conn: SipConnection) {
            if (activeConnection == conn) {
                activeConnection = null
            }
        }

        fun getPhoneAccountHandle(context: Context): PhoneAccountHandle {
            return PhoneAccountHandle(
                ComponentName(context, SipConnectionService::class.java),
                PHONE_ACCOUNT_ID
            )
        }

        fun ensurePhoneAccountRegistered(context: Context): PhoneAccountHandle {
            val handle = getPhoneAccountHandle(context)
            runCatching {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return handle
                val account = PhoneAccount.builder(handle, "PulsePhone IP Calling")
                    .setCapabilities(PhoneAccount.CAPABILITY_SELF_MANAGED)
                    .addSupportedUriScheme("sip")
                    .build()
                tm.registerPhoneAccount(account)
            }.onFailure { err ->
                Log.w(TAG, "Unable to register SIP PhoneAccount: ${err.message}")
            }
            return handle
        }

        fun reportIncomingCall(
            context: Context,
            accountId: Long,
            accountLabel: String,
            remoteNumber: String,
            displayName: String?
        ): Boolean {
            return runCatching {
                val handle = ensurePhoneAccountRegistered(context)
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return false
                val extras = Bundle().apply {
                    putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                    putString(EXTRA_CALL_SOURCE, "IP_SIP")
                    putLong(EXTRA_SIP_ACCOUNT_ID, accountId)
                    putString(EXTRA_SIP_ACCOUNT_LABEL, accountLabel)
                    putString(EXTRA_SIP_REMOTE_NUMBER, remoteNumber)
                    if (!displayName.isNullOrBlank()) {
                        putString(EXTRA_SIP_DISPLAY_NAME, displayName)
                    }
                    putParcelable(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS, Uri.fromParts("sip", remoteNumber, null))
                }
                tm.addNewIncomingCall(handle, extras)
                true
            }.onFailure { err ->
                Log.w(TAG, "addNewIncomingCall failed: ${err.message}")
            }.getOrDefault(false)
        }

        fun markSipConnected() {
            activeConnection?.setActive()
        }

        fun markSipDisconnected(causeCode: Int = DisconnectCause.REMOTE, reason: String? = null) {
            activeConnection?.let { conn ->
                conn.setDisconnected(DisconnectCause(causeCode, reason))
                conn.destroy()
                activeConnection = null
            }
        }
    }
}
