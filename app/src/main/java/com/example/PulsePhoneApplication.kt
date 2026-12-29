package com.example

import android.app.Application
import android.content.Intent
import com.example.callerid.SmartCallerIdResolver
import com.example.data.local.CallDirection
import com.example.data.local.CallSource
import com.example.data.local.PulseDatabase
import com.example.data.preferences.PreferencesRepository
import com.example.data.remote.CustomCallerIdApiClient
import com.example.data.remote.GoogleAuthAndCloudRepository
import com.example.data.remote.GoogleDriveApi
import com.example.data.remote.GooglePeopleApi
import com.example.data.repository.DeviceContactsCallLogImporter
import com.example.data.repository.DialerContactsRepository
import com.example.data.repository.LocalTransferManager
import com.example.sip.SipCallBridgeListener
import com.example.sip.SipCoreManager
import com.example.telecom.ActiveCallManager
import com.example.telecom.CallDispatcher
import com.example.telecom.PulseCallActivity
import com.example.telecom.SipConnectionService
import com.example.workers.PulseWorkScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.linphone.core.Call
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit

class AppContainer(application: Application) {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: PulseDatabase = PulseDatabase.getInstance(application)
    val preferencesRepository: PreferencesRepository = PreferencesRepository(application)

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val peopleApi: GooglePeopleApi = Retrofit.Builder()
        .baseUrl("https://people.googleapis.com/")
        .client(okHttpClient)
        .build()
        .create(GooglePeopleApi::class.java)

    private val driveApi: GoogleDriveApi = Retrofit.Builder()
        .baseUrl("https://www.googleapis.com/")
        .client(okHttpClient)
        .build()
        .create(GoogleDriveApi::class.java)

    val customCallerIdApiClient: CustomCallerIdApiClient = CustomCallerIdApiClient(okHttpClient)

    val smartCallerIdResolver: SmartCallerIdResolver = SmartCallerIdResolver(
        preferencesRepository = preferencesRepository,
        contactDao = database.contactDao(),
        callerIdCacheDao = database.callerIdCacheDao(),
        customApiClient = customCallerIdApiClient
    )

    val googleCloudRepo: GoogleAuthAndCloudRepository = GoogleAuthAndCloudRepository(
        context = application,
        preferencesRepository = preferencesRepository,
        contactDao = database.contactDao(),
        callLogDao = database.callLogDao(),
        peopleApi = peopleApi,
        driveApi = driveApi
    )

    val deviceImporter: DeviceContactsCallLogImporter = DeviceContactsCallLogImporter(
        context = application,
        contactDao = database.contactDao(),
        callLogDao = database.callLogDao()
    )

    val dialerContactsRepository: DialerContactsRepository = DialerContactsRepository(
        context = application,
        contactDao = database.contactDao(),
        callLogDao = database.callLogDao(),
        callerIdCacheDao = database.callerIdCacheDao(),
        deviceImporter = deviceImporter,
        googleCloudRepo = googleCloudRepo,
        preferencesRepository = preferencesRepository,
        callerIdResolver = smartCallerIdResolver
    )

    val localTransferManager: LocalTransferManager = LocalTransferManager(
        context = application,
        preferencesRepository = preferencesRepository,
        contactDao = database.contactDao(),
        callLogDao = database.callLogDao()
    )

    val workScheduler: PulseWorkScheduler = PulseWorkScheduler(application)

    val activeCallManager: ActiveCallManager = ActiveCallManager(
        context = application,
        preferencesRepository = preferencesRepository,
        callerIdResolver = smartCallerIdResolver
    ).also {
        it.attachDialerRepository(dialerContactsRepository)
    }

    val callDispatcher: CallDispatcher = CallDispatcher(
        context = application,
        dialerRepository = dialerContactsRepository,
        activeCallManager = activeCallManager
    )

    val gitHubAppUpdater: com.example.updater.GitHubAppUpdater = com.example.updater.GitHubAppUpdater(
        context = application,
        okHttpClient = okHttpClient
    )

    init {
        SipCoreManager.initialize(application)
        SipCoreManager.setBridgeListener(object : SipCallBridgeListener {
            override fun onIncomingSipCall(
                accountId: Long,
                accountLabel: String,
                remoteNumber: String,
                displayName: String?
            ) {
                appScope.launch {
                    dialerContactsRepository.recordCallLog(
                        number = remoteNumber,
                        direction = CallDirection.INCOMING,
                        durationSec = 0L,
                        simSlot = 1,
                        cachedName = displayName,
                        sourceType = CallSource.IP_SIP.name,
                        accountId = accountId.toString(),
                        accountLabel = accountLabel
                    )
                }

                val reported = SipConnectionService.reportIncomingCall(
                    context = application,
                    accountId = accountId,
                    accountLabel = accountLabel,
                    remoteNumber = remoteNumber,
                    displayName = displayName
                )
                activeCallManager.onSipCallStarted(
                    accountId = accountId,
                    accountLabel = accountLabel,
                    remoteNumber = remoteNumber,
                    isIncoming = true,
                    displayName = displayName
                )
                if (!reported) {
                    runCatching {
                        val intent = Intent(application, PulseCallActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        }
                        application.startActivity(intent)
                    }
                }
            }

            override fun onSipCallStateChanged(
                accountId: Long,
                accountLabel: String,
                remoteNumber: String,
                state: Call.State,
                message: String
            ) {
                activeCallManager.onSipCallStateChanged(
                    accountId = accountId,
                    accountLabel = accountLabel,
                    remoteNumber = remoteNumber,
                    state = state,
                    message = message
                )
            }
        })
    }
}

class PulsePhoneApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
