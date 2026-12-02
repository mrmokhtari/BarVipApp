package ir.ebjame.barvip

import android.app.Application
import ir.ebjame.barvip.data.DeviceId
import ir.ebjame.barvip.data.FakeApiService
import ir.ebjame.barvip.data.Network
import ir.ebjame.barvip.data.Repository
import ir.ebjame.barvip.data.SessionStore
import ir.ebjame.barvip.notify.Notifications
import ir.ebjame.barvip.update.UpdateChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class BarVipApp : Application() {

    lateinit var repository: Repository
        private set
    lateinit var updates: UpdateChecker
        private set

    /** برای کارهای کوتاهی که نباید با بسته شدن یک صفحه لغو شوند (مثل خبر دادن توقف به سرور). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        val session = SessionStore(this)
        val api = if (BuildConfig.DEMO_MODE) FakeApiService() else Network.create(session)
        repository = Repository(api, session) { DeviceId.get(this) }
        updates = UpdateChecker(this)
        Notifications.createChannels(this)
    }
}

val android.content.Context.repository: Repository
    get() = (applicationContext as BarVipApp).repository
