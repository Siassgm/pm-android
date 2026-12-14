package pm

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import pm.data.AppDatabase
import pm.data.Repository

class PmApp : Application() {
    lateinit var repo: Repository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        repo = Repository(AppDatabase.open(this))
        scope.launch { repo.ensureGenerated() }   // top up routine entries on every app start
    }
}
