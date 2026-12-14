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
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var root: LinearLayout
    private var session: CollectorSession? = null
    private val permissionRequest = 501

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
        if (session == null) showLogin() else showWelcome()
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
        continueButton.setOnClickListener { showTrackingPanel() }
    }

    private fun showTrackingPanel() {
        text("Olá, ${session?.collectorName ?: "Cobrador"}", 23f, true)
        text(session?.companyName ?: "Empresa APIPAX", 16f, true)
        text("APIPAX · Gestão empresarial", 12f, false)
        text("Desenvolvido por CardososSystem", 11f, false)
        text("A localização periódica é registrada apenas durante a jornada ativada neste aparelho. A empresa deve informar previamente o funcionário sobre esta finalidade e os horários de rastreamento.", 14f, false)
        val disclosure = CheckBox(this).apply {
            text = "Estou ciente de que, ao iniciar, o GPS deste aparelho corporativo será compartilhado com a empresa enquanto o rastreamento estiver ativo."
            isChecked = getPreferences(MODE_PRIVATE).getBoolean("tracking_disclosure_ack", false)
        }
        root.addView(disclosure, match())
        disclosure.setOnCheckedChangeListener { _, checked ->
            getPreferences(MODE_PRIVATE).edit().putBoolean("tracking_disclosure_ack", checked).apply()
        }
        val status = text("O rastreamento está desligado.", 14f, false)
        val start = button("Iniciar rastreamento da jornada")
        root.addView(start, match())
        val stop = button("Encerrar rastreamento")
        root.addView(stop, match())
        val logout = button("Sair da conta")
        root.addView(logout, match())
        start.setOnClickListener {
            if (!disclosure.isChecked) {
                status.text = "Confirme a ciência do aviso antes de iniciar."
                return@setOnClickListener
            }
            if (!hasLocationPermissions()) {
                requestPermissionsNow()
                status.text = "Autorize a localização precisa e as notificações para continuar."
                return@setOnClickListener
            }
            try {
                LocationTrackingService.start(this)
                status.text = "Solicitação enviada. Confira a notificação permanente do Android para confirmar que está ativo."
            } catch (e: Exception) {
                status.text = e.message ?: "Não foi possível iniciar o serviço."
            }
        }
        stop.setOnClickListener {
            stopService(Intent(this, LocationTrackingService::class.java))
            status.text = "Solicitação de encerramento enviada."
        }
        logout.setOnClickListener {
            stopService(Intent(this, LocationTrackingService::class.java))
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
        ActivityCompat.requestPermissions(this, permissions.toTypedArray(), permissionRequest)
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
