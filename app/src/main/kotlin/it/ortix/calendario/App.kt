package it.ortix.calendario

import android.app.Application
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Configuration
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import it.ortix.calendario.cronologia.Componenti
import it.ortix.calendario.data.Repo
import it.ortix.calendario.notify.Notifier
import java.util.concurrent.TimeUnit

class App : Application(), Configuration.Provider {
    override val workManagerConfiguration = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        Notifier.createChannels(this)
        Repo.init(this)
        Componenti.apply(this, Repo.settings.cronologia)
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "sincronizza", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).build(),
        )
    }
}

/** Con l'app chiusa: controlla la cartella e riprogramma promemoria e widget. */
class SyncWorker(context: android.content.Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Repo.loaded()
        Repo.sync()
        Repo.refresh()
        return Result.success()
    }
}
