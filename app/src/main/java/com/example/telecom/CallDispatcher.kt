package com.example.telecom

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import com.example.data.local.CallDirection
import com.example.data.local.CallSource
import com.example.data.repository.DialerContactsRepository
import com.example.sip.SipCoreManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Unified representation of any callable line (physical SIM or registered SIP / IP account).
 */
sealed class CallOption {
    abstract val label: String
    abstract val optionKey: String

    data class Sim(
        val subId: Int?,
        val slotIndex: Int,
        override val label: String
    ) : CallOption() {
        override val optionKey: String = "sim_${slotIndex}_${subId ?: "default"}"
    }

    data class Sip(
        val accountId: Long,
        override val label: String,
        val isRegistered: Boolean
    ) : CallOption() {
        override val optionKey: String = "sip_$accountId"
    }
}

/**
 * Shared call dispatcher used identically by the Dialpad call buttons and Recents/Call Log Line Picker.
 */
class CallDispatcher(
    private val context: Context,
    private val dialerRepository: DialerContactsRepository,
    private val activeCallManager: ActiveCallManager
) {
    @SuppressLint("MissingPermission")
    suspend fun placeCall(rawNumber: String, option: CallOption): Result<String> {
        val number = rawNumber.trim()
        if (number.isBlank()) {
            return Result.failure(IllegalArgumentException("Enter a phone number first."))
        }

        return when (option) {
            is CallOption.Sim -> {
                dialerRepository.placeOutgoingCall(number, option.slotIndex)
            }
            is CallOption.Sip -> withContext(Dispatchers.Main) {
                val liveConnected = SipCoreManager.isAccountConnected(option.accountId) || option.isRegistered
                if (!liveConnected) {
                    return@withContext Result.failure(
                        IllegalStateException("${option.label} is currently disconnected")
                    )
                }

                // Archive outgoing SIP call in unlimited local Room Call Log
                val identity = dialerRepository.resolveCallerIdentity(number)
                dialerRepository.recordCallLog(
                    number = number,
                    direction = CallDirection.OUTGOING,
                    durationSec = 0L,
                    simSlot = 1,
                    cachedName = identity.displayName.takeIf { it != number },
                    cachedPhotoUri = identity.photoUri,
                    sourceType = CallSource.IP_SIP.name,
                    accountId = option.accountId.toString(),
                    accountLabel = option.label
                )

                val handle = SipConnectionService.ensurePhoneAccountRegistered(context)
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                val outgoingExtras = Bundle().apply {
                    putString(SipConnectionService.EXTRA_CALL_SOURCE, CallSource.IP_SIP.name)
                    putLong(SipConnectionService.EXTRA_SIP_ACCOUNT_ID, option.accountId)
                    putString(SipConnectionService.EXTRA_SIP_ACCOUNT_LABEL, option.label)
                    putString(SipConnectionService.EXTRA_SIP_REMOTE_NUMBER, number)
                }
                val telecomExtras = Bundle().apply {
                    putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                    putBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS, outgoingExtras)
                }

                val placedViaTelecom = if (tm != null) {
                    runCatching {
                        val sipUri = Uri.fromParts("sip", number, null)
                        tm.placeCall(sipUri, telecomExtras)
                        true
                    }.getOrDefault(false)
                } else {
                    false
                }

                if (!placedViaTelecom) {
                    // Direct fallback into Linphone Core + unified Call Activity if Telecom restricts self-managed outgoing
                    val sipRes = SipCoreManager.placeOutgoingCall(number, option.accountId)
                    if (sipRes.isFailure) return@withContext sipRes
                    activeCallManager.onSipCallStarted(
                        accountId = option.accountId,
                        accountLabel = option.label,
                        remoteNumber = number,
                        isIncoming = false,
                        displayName = identity.displayName.takeIf { it != number }
                    )
                    launchUnifiedCallActivity()
                } else {
                    launchUnifiedCallActivity()
                }

                Result.success("Calling $number via ${option.label}")
            }
        }
    }

    private fun launchUnifiedCallActivity() {
        runCatching {
            val intent = Intent(context, PulseCallActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            context.startActivity(intent)
        }
    }
}
