package com.example

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.example.data.export.BussidBundleExporter
import com.example.data.manifest.ManifestManager
import com.example.data.pipeline.AudioProcessor
import com.example.data.pipeline.PassThroughAudioProcessor
import com.example.data.preferences.ThemePreferences
import com.example.data.storage.StorageRepository
import com.example.data.update.AppUpdateChecker
import com.example.service.ImportController

/**
 * Simple manual dependency container keeping MVP architecture clean and testable without Hilt.
 */
class AppContainer(context: Context) {
    val manifestManager: ManifestManager = ManifestManager(context)

    // Plug in a Media3TransformerAudioProcessor or FFmpegAudioProcessor here later.
    val audioProcessor: AudioProcessor = PassThroughAudioProcessor()

    val storageRepository: StorageRepository = StorageRepository(
        context = context,
        manifestManager = manifestManager,
        audioProcessor = audioProcessor
    )

    val importController: ImportController = ImportController()
    val bundleExporter: BussidBundleExporter = BussidBundleExporter(context)
    val themePreferences: ThemePreferences = ThemePreferences(context)
    val appUpdateChecker: AppUpdateChecker = AppUpdateChecker(context)
}

class BussidImporterApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        createNotificationChannel()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                IMPORT_CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        const val IMPORT_CHANNEL_ID = "bussid_bulk_import_channel"
    }
}
