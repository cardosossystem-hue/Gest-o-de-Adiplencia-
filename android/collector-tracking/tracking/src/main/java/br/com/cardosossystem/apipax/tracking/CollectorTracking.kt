package br.com.cardosossystem.apipax.tracking

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/** Núcleo de integração; iniciar somente após aviso, aceite e permissões do Android. */
data class CollectorTrackingConfig(
    val supabaseUrl: String,
    val publishableKey: String,
    val organizationId: String,
    val collectorUserId: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochSeconds: Long
)

object CollectorTracking {
    /** Chamar a partir de uma ação explícita com o aplicativo visível. */
    fun start(context: Context, config: CollectorTrackingConfig) {
        require(config.supabaseUrl.startsWith("https://"))
        require(config.organizationId.isNotBlank() && config.collectorUserId.isNotBlank())
        require(config.accessToken.isNotBlank() && config.refreshToken.isNotBlank())
        val intent = Intent(context, CollectorLocationService::class.java).apply {
            action = CollectorLocationService.ACTION_START
            putExtra(CollectorLocationService.EXTRA_URL, config.supabaseUrl.trimEnd('/'))
            putExtra(CollectorLocationService.EXTRA_KEY, config.publishableKey)
            putExtra(CollectorLocationService.EXTRA_ORG, config.organizationId)
            putExtra(CollectorLocationService.EXTRA_USER, config.collectorUserId)
            putExtra(CollectorLocationService.EXTRA_ACCESS, config.accessToken)
            putExtra(CollectorLocationService.EXTRA_REFRESH, config.refreshToken)
            putExtra(CollectorLocationService.EXTRA_EXPIRY, config.expiresAtEpochSeconds)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun stop(context: Context) {
        context.startService(Intent(context, CollectorLocationService::class.java).apply {
            action = CollectorLocationService.ACTION_STOP
        })
    }
}
