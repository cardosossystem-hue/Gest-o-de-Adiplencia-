package br.com.cardosossystem.apipaxcollector

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var root: LinearLayout
    private var session: CollectorSession? = null
    private val locationPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasLocationPermissions()) {
            if (!trackingConsentAccepted()) saveTrackingConsentAndStart()
            else { LocationTrackingService.start(this); showScreen() }
        } else showScreen()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        session = SecureStore.get(this, LocationTrackingService.SESSION_KEY)?.let(::parseSession)
        showScreen()
    }

    private fun showScreen() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 32, 28, 28)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val scroll = ScrollView(this).apply { addView(root) }
        setContentView(scroll)
        text("APIPAX", 30f, true)
        text("Acesso móvel da empresa", 14f, false)
        if (session == null) showLogin() else { if (!trackingConsentAccepted()) showTrackingConsent() else { if (getPreferences(MODE_PRIVATE).getBoolean("tracking_enabled", false) && hasLocationPermissions()) LocationTrackingService.start(this); showWelcome() } }
    }

    private fun showLogin() {
        text("Acesso do cobrador", 21f, true)
        text("Entre com o mesmo e-mail e senha cadastrados pela empresa no APIPAX. Somente contas ativas com cargo Cobrador serão aceitas.", 14f, false)
        val email = EditText(this).apply { hint = "E-mail corporativo"; inputType = 33 }
        val password = EditText(this).apply { hint = "Senha"; inputType = 129 }
        root.addView(email, match())
        root.addView(password, match())
        val status = text("A localização não será iniciada durante o login.", 13f, false)
        val login = button("Entrar")
        root.addView(login, match())
        login.setOnClickListener {
            login.isEnabled = false
            status.text = "Validando acesso..."
            executor.execute {
                try {
                    val newSession = SupabaseApi.signIn(email.text.toString().trim(), password.text.toString())
                    SupabaseApi.registerDevice(newSession, SecureStore.deviceId(this))
                    SecureStore.put(this, LocationTrackingService.SESSION_KEY, sessionJson(newSession))
                    runOnUiThread {
                        session = newSession
                        if (trackingConsentAccepted()) getPreferences(MODE_PRIVATE).edit().putBoolean("tracking_enabled", true).apply()
                        showScreen()
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        status.text = e.message ?: "Não foi possível entrar."
                        login.isEnabled = true
                    }
                }
            }
        }
    }

    private fun showWelcome() {
        root.gravity = Gravity.CENTER_HORIZONTAL
        root.setPadding(30, 56, 30, 36)
        val logo = TextView(this).apply {
            text = "API PAX"
            textSize = 38f
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.rgb(13, 51, 75))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            letterSpacing = 0.02f
        }
        root.addView(logo, match())
        text("SEJA BEM-VINDO", 15f, true).apply {
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.rgb(70, 91, 106))
        }
        text(session?.collectorName ?: "Cobrador", 17f, true).apply {
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.rgb(20, 107, 112))
        }
        text(session?.companyName ?: "Empresa cadastrada", 16f, false).apply { gravity = Gravity.CENTER }
        val continueButton = button("Continuar").apply {
            textSize = 17f
            isAllCaps = false
            setTextColor(android.graphics.Color.WHITE)
            backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.rgb(18, 107, 112))
        }
        root.addView(continueButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 58).apply {
            topMargin = 18
            bottomMargin = 14
        })
        val version = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0.1" } catch (_: Exception) { "1.0.1" }
        text("APIPAX · VERSÃO $version", 12f, true).apply { gravity = Gravity.CENTER }
        val ready = TextView(this).apply {
            text = "APP PRONTO"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.WHITE)
            setPadding(12, 9, 12, 9)
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 12f
                setColor(android.graphics.Color.rgb(20, 169, 145))
            }
        }
        root.addView(ready, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = 34
            rightMargin = 34
            topMargin = 8
            bottomMargin = 22
        })
        val instagram = TextView(this).apply {
            text = "◎  CardososSystem"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.rgb(70, 91, 106))
            setPadding(16, 12, 16, 12)
            setOnClickListener {
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.instagram.com/cardosossystem/")))
            }
        }
        root.addView(instagram, match())
        val updateStatus = text("Verificando atualizações...", 12f, false).apply { gravity = Gravity.CENTER }
        val updateButton = button("Atualizar APIPAX").apply {
            visibility = android.view.View.GONE
            isAllCaps = false
        }
        root.addView(updateButton, match())
        AppUpdater.check(this) { update, error ->
            if (update != null) {
                updateStatus.text = "Nova versão disponível: " + update.version
                updateButton.visibility = android.view.View.VISIBLE
                updateButton.setOnClickListener {
                    updateButton.isEnabled = false
                    updateStatus.text = "Baixando atualização..."
                    AppUpdater.downloadAndInstall(this, update) { installError ->
                        updateButton.isEnabled = true
                        updateStatus.text = installError ?: "Confirme a instalação na tela do Android."
                    }
                }
            } else {
                updateStatus.text = if (error == null) "Aplicativo atualizado" else "Não foi possível verificar atualizações agora."
            }
        }
        continueButton.setOnClickListener { showTrackingPanel() }
    }

    private fun trackingConsentAccepted(): Boolean =
        getPreferences(MODE_PRIVATE).getBoolean("tracking_consent_accepted", false)

    private fun showTrackingConsent() {
        root.gravity = Gravity.CENTER_VERTICAL
        root.setPadding(28, 36, 28, 28)
        text("Ativar localização da jornada", 23f, true)
        text("Olá, " + (session?.collectorName ?: "Cobrador"), 18f, true)
        text(session?.companyName ?: "Empresa cadastrada", 16f, false)
        text("Para registrar rotas e visitas durante o expediente, o APIPAX precisa da localização deste aparelho corporativo enquanto a jornada estiver em andamento.", 15f, false)
        text("A localização será compartilhada com a empresa vinculada à sua conta. O serviço ficará indicado por uma notificação permanente do Android enquanto estiver ativo. Você poderá encerrar a jornada no aplicativo.", 14f, false)
        text("Esta confirmação será solicitada uma única vez por instalação. Se o aplicativo for desinstalado e instalado novamente, a confirmação será apresentada outra vez.", 14f, false)
        val status = text("Leia as informações e escolha se deseja ativar a localização.", 13f, false)
        val accept = button("Aceitar e ativar localização")
        root.addView(accept, match())
        val decline = button("Agora não")
        root.addView(decline, match())
        accept.setOnClickListener {
            if (hasLocationPermissions()) saveTrackingConsentAndStart()
            else { status.text = "Autorize a localização precisa e as notificações do APIPAX."; requestPermissionsNow() }
        }
        decline.setOnClickListener {
            status.text = "A localização não foi ativada. Para usar as rotas e registrar visitas, será necessário aceitar a localização da jornada."
        }
    }

    private fun saveTrackingConsentAndStart() {
        getPreferences(MODE_PRIVATE).edit().putBoolean("tracking_consent_accepted", true).putBoolean("tracking_enabled", true).apply()
        try { LocationTrackingService.start(this) } catch (_: Exception) {}
        showScreen()
    }

    private fun showTrackingPanel() {
        text("Olá, " + (session?.collectorName ?: "Cobrador"), 23f, true)
        text(session?.companyName ?: "Empresa APIPAX", 16f, true)
        text("APIPAX · Gestão empresarial", 12f, false)
        text("Desenvolvido por CardososSystem", 11f, false)
        val status = text("A localização da jornada está ativa quando a notificação APIPAX aparece no Android.", 14f, false)
        val stop = button("Encerrar rastreamento")
        root.addView(stop, match())
        val start = button("Retomar rastreamento")
        root.addView(start, match())
        val logout = button("Sair da conta")
        root.addView(logout, match())
        start.setOnClickListener {
            if (!hasLocationPermissions()) { requestPermissionsNow(); status.text = "Autorize novamente a localização e as notificações." }
            else {
                getPreferences(MODE_PRIVATE).edit().putBoolean("tracking_enabled", true).apply()
                LocationTrackingService.start(this)
                status.text = "Solicitação enviada para retomar a jornada."
            }
        }
        stop.setOnClickListener {
            stopService(Intent(this, LocationTrackingService::class.java))
            getPreferences(MODE_PRIVATE).edit().putBoolean("tracking_enabled", false).apply()
            status.text = "Jornada encerrada neste aparelho."
        }
        logout.setOnClickListener {
            stopService(Intent(this, LocationTrackingService::class.java))
            getPreferences(MODE_PRIVATE).edit().putBoolean("tracking_enabled", false).apply()
            SecureStore.remove(this, LocationTrackingService.SESSION_KEY)
            session = null
            showScreen()
        }
    }

    private fun hasLocationPermissions(): Boolean {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val notifications = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return (fine || coarse) && notifications
    }

    private fun requestPermissionsNow() {
        val permissions = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        locationPermissionLauncher.launch(permissions.toTypedArray())
    }

    private fun text(value: String, size: Float, bold: Boolean): TextView {
        val view = TextView(this).apply {
            text = value
            textSize = size
            setPadding(0, 10, 0, 10)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        root.addView(view, match())
        return view
    }

    private fun button(label: String) = Button(this).apply { text = label }
    private fun match() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
        bottomMargin = 12
    }

    private fun parseSession(raw: String): CollectorSession? = try {
        val j = JSONObject(raw)
        CollectorSession(j.getString("access"), j.getString("refresh"), j.getLong("expires"), j.getString("user"), j.getString("org"), j.optString("collector_name", "Cobrador"), j.optString("company_name", "Empresa APIPAX"))
    } catch (_: Exception) { null }

    private fun sessionJson(s: CollectorSession) = JSONObject()
        .put("access", s.accessToken).put("refresh", s.refreshToken).put("expires", s.expiresAt)
        .put("user", s.userId).put("org", s.organizationId).put("collector_name", s.collectorName).put("company_name", s.companyName).toString()

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }
}
