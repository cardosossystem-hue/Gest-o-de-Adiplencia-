package br.com.cardosossystem.apipaxcollector

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.text.Html
import java.time.LocalDate
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import org.json.JSONObject
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var frame: FrameLayout
    private var session: CollectorSession? = null
    private var currentScreen = Screen.LOGIN

    private enum class Screen { LOGIN, WELCOME, CONSENT, HOME }

    private val locationPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasLocationPermissions()) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("tracking_enabled", true).apply()
            try { LocationTrackingService.start(this) } catch (_: Exception) {}
        } else {
            getPreferences(MODE_PRIVATE).edit().putBoolean("tracking_enabled", false).apply()
        }
        // A decisão sobre os termos já foi gravada antes da solicitação das permissões
        // do Android; negar uma permissão não faz os termos reaparecerem no próximo login.
        showHome()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = NAVY
        window.navigationBarColor = Color.WHITE
        if (Build.VERSION.SDK_INT >= 26) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        // Exige autenticação após encerramento do processo. A sessão segura continua disponível
        // para o serviço de GPS, mas não mantém o usuário autenticado na abertura do app.
        // Ao abrir o app para autenticação, encerra uma jornada anterior e remove a notificação persistente.
        // Ao avançar em Continuar, a jornada autorizada poderá ser iniciada novamente.
        stopService(Intent(this, LocationTrackingService::class.java))
        session = null
        showLogin()
    }

    private fun setupFrame() {
        frame = FrameLayout(this).apply {
            setBackgroundColor(BG)
            fitsSystemWindows = true
        }
        setContentView(frame)
    }

    private fun showLogin() {
        currentScreen = Screen.LOGIN
        setupFrame()

        // Recria a identidade da tela de login do sistema APIPAX:
        // cartão centralizado, apresentação azul-petróleo e formulário branco.
        val page = centeredPage()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), LINE)
            }
            clipToOutline = true
            elevation = dp(8).toFloat()
        }
        page.addView(card, pageParams())

        val story = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(28), dp(26), dp(28), dp(26))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(NAVY, BLUE, TEAL)
            ).apply { cornerRadius = dp(22).toFloat() }
        }
        card.addView(story, LinearLayout.LayoutParams(-1, -2))
        addWordmark(story, 32f, true)
        val tag = TextView(this).apply {
            text = "●  PLATAFORMA DE GESTÃO"
            textSize = 10f
            letterSpacing = 0.10f
            setTextColor(MINT)
            setPadding(0, dp(8), 0, dp(14))
        }
        story.addView(tag)
        val headline = TextView(this).apply {
            text = "Gestão clara. Cuidado em cada detalhe."
            textSize = 25f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setLineSpacing(dp(2).toFloat(), 1.0f)
        }
        story.addView(headline)
        val copy = TextView(this).apply {
            text = "Organize sua operação, acompanhe suas visitas e mantenha as informações da sua empresa em um só lugar."
            textSize = 13f
            setTextColor(Color.rgb(198, 220, 227))
            setLineSpacing(dp(3).toFloat(), 1.0f)
            setPadding(0, dp(10), 0, dp(12))
        }
        story.addView(copy)
        val storyFoot = TextView(this).apply {
            text = "APIPAX · Aplicativo do cobrador\nUma solução CardososSystem"
            textSize = 11f
            setTextColor(Color.rgb(205, 226, 231))
            setLineSpacing(dp(3).toFloat(), 1.0f)
        }
        story.addView(storyFoot)

        val formSide = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(30), dp(28), dp(26))
            setBackgroundColor(Color.WHITE)
        }
        card.addView(formSide, LinearLayout.LayoutParams(-1, -2))
        val eyebrow = addText(formSide, "ÁREA RESTRITA DO COBRADOR", 10f, TEAL, true, 0, 0, 0, 8)
        eyebrow.letterSpacing = 0.10f
        addText(formSide, "Acesse sua conta", 26f, INK, true, 0, 0, 0, 8)
        addText(formSide, "Informe seus dados para continuar no aplicativo.", 13f, MUTED, false, 0, 0, 0, 22)

        val username = input("Nome de usuário", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        val password = input("Sua senha", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        cardField(formSide, "USUÁRIO", username)
        cardField(formSide, "SENHA", password)

        val status = addText(formSide, "Conexão segura · Acesso protegido", 11f, MUTED, false, 0, 6, 0, 8)
        val enter = primaryButton("ACESSAR PAINEL   →")
        card.addView(enter, LinearLayout.LayoutParams(-1, dp(54)).apply {
            setMargins(dp(28), dp(0), dp(28), dp(12))
        })
        enter.setOnClickListener {
            val userValue = username.text.toString().trim()
            val passValue = password.text.toString()
            if (userValue.isBlank() || passValue.isBlank()) {
                status.text = "Informe seu nome de usuário e sua senha."
                return@setOnClickListener
            }
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .hideSoftInputFromWindow(password.windowToken, 0)
            username.clearFocus()
            password.clearFocus()
            enter.isEnabled = false
            status.text = "Validando acesso..."
            executor.execute {
                try {
                    val newSession = SupabaseApi.signIn(userValue, passValue)
                    if (newSession.role == "collector") SupabaseApi.registerDevice(newSession, SecureStore.deviceId(this))
                    SecureStore.put(this, LocationTrackingService.SESSION_KEY, sessionJson(newSession))
                    runOnUiThread {
                        session = newSession
                        password.text.clear()
                        showWelcome()
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        status.text = e.message ?: "Não foi possível entrar. Confira os dados."
                        enter.isEnabled = true
                    }
                }
            }
        }
        addText(card, "Desenvolvido por CardososSystem", 10f, MUTED, false, 0, 8, 0, 18).gravity = Gravity.CENTER
    }

    private fun cardField(parent: LinearLayout, label: String, field: EditText) {
        val caption = TextView(this).apply {
            text = label
            textSize = 10f
            letterSpacing = 0.08f
            setTextColor(MUTED)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        parent.addView(caption, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(6)
        })
        parent.addView(field, fieldParams().apply { bottomMargin = dp(14) })
    }

    private fun showWelcome() {
        currentScreen = Screen.WELCOME
        setupFrame()

        // Tela de boas-vindas baseada na referência enviada: fundo branco,
        // marca central, identificação do cobrador/empresa e botão azul.
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(24), dp(28), dp(24))
        }
        frame.addView(page, FrameLayout.LayoutParams(-1, -1))

        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        page.addView(brand, LinearLayout.LayoutParams(-1, -2))

        val symbol = TextView(this).apply {
            text = "X"
            textSize = 112f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setTextColor(Color.rgb(20, 91, 190))
            letterSpacing = -0.10f
            includeFontPadding = false
        }
        brand.addView(symbol, LinearLayout.LayoutParams(-1, dp(116)))

        val word = SpannableString("APIPAX")
        word.setSpan(ForegroundColorSpan(NAVY), 0, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        word.setSpan(ForegroundColorSpan(Color.rgb(20, 91, 190)), 3, 6, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val wordmark = TextView(this).apply {
            text = word
            textSize = 29f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            letterSpacing = 0.015f
            setPadding(0, 0, 0, dp(26))
        }
        brand.addView(wordmark)

        addText(page, if (session?.role == "seller") "ÁREA DO VENDEDOR" else "SEJA BEM-VINDO", 13f, MUTED, false, 0, 4, 0, 8).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.06f
        }
        addText(page, session?.collectorName ?: "Cobrador", 15f, Color.rgb(35, 100, 157), true, 0, 0, 0, 6).apply {
            gravity = Gravity.CENTER
        }
        addText(page, session?.companyName ?: "Empresa vinculada", 14f, MUTED, false, 0, 0, 0, 22).apply {
            gravity = Gravity.CENTER
        }

        val continueButton = Button(this).apply {
            text = "Continuar"
            isAllCaps = false
            textSize = 17f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.rgb(20, 112, 207))
                cornerRadius = dp(9).toFloat()
            }
            backgroundTintList = null
            stateListAnimator = null
            minHeight = dp(54)
            minimumHeight = dp(54)
        }
        page.addView(continueButton, LinearLayout.LayoutParams(-1, dp(56)).apply {
            leftMargin = dp(8); rightMargin = dp(8); topMargin = dp(2)
        })
        continueButton.setOnClickListener {
            if (session?.role == "collector" && !trackingConsentAccepted()) showConsent()
            else {
                if (session?.role == "collector" && hasLocationPermissions()) {
                    getPreferences(MODE_PRIVATE).edit().putBoolean("tracking_enabled", true).apply()
                    try { LocationTrackingService.start(this) } catch (_: Exception) {}
                }
                showHome()
            }
        }

        addText(page, "VERSÃO © ${BuildConfig.VERSION_NAME}", 11f, NAVY, true, 0, 20, 0, 12).apply {
            gravity = Gravity.CENTER
        }
        val ready = TextView(this).apply {
            text = "APP PRONTO"
            textSize = 12f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            letterSpacing = 0.04f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.rgb(22, 177, 145))
                cornerRadius = dp(5).toFloat()
            }
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        page.addView(ready, LinearLayout.LayoutParams(-1, dp(34)).apply {
            leftMargin = dp(34); rightMargin = dp(34); bottomMargin = dp(22)
        })
        addText(page, "APIPAX  ·  CardososSystem", 12f, MUTED, false, 0, 0, 0, 0).apply {
            gravity = Gravity.CENTER
        }
    }

    private fun showConsent() {
        currentScreen = Screen.CONSENT
        setupFrame()
        val page = centeredPage()
        val card = card()
        page.addView(card, pageParams())
        addWordmark(card, 32f)
        addText(card, "Localização da jornada", 22f, INK, true, 0, 20, 0, 8)
        addText(card, "Para registrar rotas e visitas durante o expediente, o APIPAX precisa da localização deste aparelho. A localização será compartilhada com a empresa vinculada à sua conta.", 14f, MUTED, false, 0, 0, 0, 12)
        addText(card, "Enquanto a localização em segundo plano estiver ativa, o Android exige uma notificação permanente informando que o serviço está ativo.", 13f, MUTED, false, 0, 0, 0, 18)
        val status = addText(card, "Esta confirmação será solicitada uma única vez por instalação.", 12f, MUTED, false, 0, 0, 0, 12)
        val accept = primaryButton("Aceitar e continuar")
        card.addView(accept, buttonParams(54))
        accept.setOnClickListener {
            // Registra o aceite uma única vez por instalação, independentemente
            // da decisão posterior sobre as permissões de localização do Android.
            saveTrackingConsent()
            if (hasLocationPermissions()) {
                getPreferences(MODE_PRIVATE).edit().putBoolean("tracking_enabled", true).apply()
                try { LocationTrackingService.start(this) } catch (_: Exception) {}
                showHome()
            } else {
                status.text = "Aceite registrado. Agora o Android solicitará as permissões necessárias para a localização."
                requestPermissionsNow()
            }
        }
        val later = secondaryButton("Agora não")
        card.addView(later, buttonParams(48))
        later.setOnClickListener { showHome() }
    }

    private fun showSellerHome() {
        currentScreen = Screen.HOME
        setupFrame()
        val scroll = ScrollView(this).apply { isFillViewport = true }
        frame.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        val panel = card()
        scroll.addView(panel)
        addWordmark(panel, 28f)
        addText(panel, session?.companyName ?: "Empresa", 13f, MUTED, false, 0, 0, 0, 4)
        addText(panel, "Olá, " + (session?.collectorName ?: "Vendedor"), 21f, INK, true, 0, 16, 0, 4)
        addText(panel, "Nova proposta de adesão", 17f, TEAL, true, 0, 14, 0, 6)
        addText(panel, "A proposta será enviada ao escritório. O contrato só será criado após a confirmação.", 13f, MUTED, false, 0, 0, 0, 16)
        val name=input("Nome completo", android.text.InputType.TYPE_CLASS_TEXT)
        val cpf=input("CPF", android.text.InputType.TYPE_CLASS_NUMBER)
        val rg=input("RG", android.text.InputType.TYPE_CLASS_TEXT)
        val phone=input("Telefone / WhatsApp", android.text.InputType.TYPE_CLASS_PHONE)
        val birth=input("Nascimento AAAA-MM-DD", android.text.InputType.TYPE_CLASS_DATETIME)
        val email=input("E-mail (opcional)", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val address=input("Logradouro", android.text.InputType.TYPE_CLASS_TEXT)
        val number=input("Número", android.text.InputType.TYPE_CLASS_TEXT)
        val complement=input("Complemento", android.text.InputType.TYPE_CLASS_TEXT)
        val neighborhood=input("Bairro", android.text.InputType.TYPE_CLASS_TEXT)
        val city=input("Cidade", android.text.InputType.TYPE_CLASS_TEXT)
        val state=input("UF", android.text.InputType.TYPE_CLASS_TEXT)
        val postal=input("CEP", android.text.InputType.TYPE_CLASS_NUMBER)
        val fee=input("Taxa de adesão (R$)", android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val due=input("Primeiro vencimento AAAA-MM-DD", android.text.InputType.TYPE_CLASS_DATETIME)
        due.setText(LocalDate.now().plusMonths(1).toString())
        fee.setText("0,00")
        cardField(panel,"NOME COMPLETO *",name); cardField(panel,"CPF *",cpf); cardField(panel,"RG",rg)
        cardField(panel,"TELEFONE *",phone); cardField(panel,"NASCIMENTO",birth); cardField(panel,"E-MAIL",email)
        cardField(panel,"LOGRADOURO *",address); cardField(panel,"NÚMERO *",number); cardField(panel,"COMPLEMENTO",complement)
        cardField(panel,"BAIRRO *",neighborhood); cardField(panel,"CIDADE *",city); cardField(panel,"UF",state)
        cardField(panel,"CEP *",postal)
        addText(panel,"PLANO *",10f,MUTED,true,0,8,0,6)
        val spinner=Spinner(this); panel.addView(spinner,LinearLayout.LayoutParams(-1,dp(52)))
        cardField(panel,"TAXA DE ADESÃO",fee); cardField(panel,"PRIMEIRO VENCIMENTO *",due)
        val status=addText(panel,"Carregando planos...",12f,MUTED,false,0,8,0,8)
        val submit=primaryButton("ENVIAR VENDA AO ESCRITÓRIO"); panel.addView(submit,buttonParams(54))
        val print=secondaryButton("Imprimir última proposta"); panel.addView(print,buttonParams(48))
        var plans:List<org.json.JSONObject> = emptyList()
        var receipt:org.json.JSONObject? = null
        executor.execute {
            try {
                val loaded=SupabaseApi.getSellerPlans(session ?: throw IllegalStateException("Sessão expirada."))
                runOnUiThread {
                    plans=loaded
                    spinner.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,plans.map { it.optString("plan_name") + " · R$ " + it.optString("monthly_amount") })
                    status.text=if(plans.isEmpty()) "A empresa não configurou planos ativos." else "Venda sujeita à confirmação do escritório."
                    submit.isEnabled=plans.isNotEmpty()
                }
            } catch(e:Exception) { runOnUiThread { status.text=e.message ?: "Falha ao carregar planos."; submit.isEnabled=false } }
        }
        print.setOnClickListener { val r=receipt; if(r==null) status.text="Envie uma proposta primeiro." else printSellerReceipt(r) }
        submit.setOnClickListener {
            val current=session
            if(current==null) { status.text="Sessão expirada."; return@setOnClickListener }
            val plan=plans.getOrNull(spinner.selectedItemPosition)
            if(plan==null) { status.text="Selecione um plano."; return@setOnClickListener }
            val required=listOf(name,cpf,phone,address,number,neighborhood,city,postal,due)
            if(required.any { it.text.toString().trim().isBlank() }) { status.text="Preencha os campos obrigatórios."; return@setOnClickListener }
            if(cpf.text.toString().filter { it.isDigit() }.length!=11) { status.text="CPF deve conter 11 números."; return@setOnClickListener }
            if(!runCatching { LocalDate.parse(due.text.toString().trim()) }.isSuccess) { status.text="Data de vencimento inválida. Use AAAA-MM-DD."; return@setOnClickListener }
            val customer=org.json.JSONObject()
                .put("full_name",name.text.toString().trim()).put("cpf",cpf.text.toString().filter { it.isDigit() })
                .put("rg",rg.text.toString().trim()).put("birth_date",birth.text.toString().trim())
                .put("phone",phone.text.toString().trim()).put("email",email.text.toString().trim())
                .put("address_line",address.text.toString().trim()).put("address_number",number.text.toString().trim())
                .put("complement",complement.text.toString().trim()).put("neighborhood",neighborhood.text.toString().trim())
                .put("city",city.text.toString().trim()).put("state",state.text.toString().trim().uppercase())
                .put("postal_code",postal.text.toString().filter { it.isDigit() }).put("notes","")
            val amount=fee.text.toString().trim().replace(",",".").toDoubleOrNull() ?: 0.0
            submit.isEnabled=false; status.text="Enviando proposta..."
            executor.execute {
                try {
                    val id=SupabaseApi.submitSellerSale(current,customer,plan.optString("plan_code"),amount,due.text.toString().trim())
                    val r=org.json.JSONObject().put("id",id).put("customer",name.text.toString())
                        .put("cpf",cpf.text.toString()).put("phone",phone.text.toString())
                        .put("plan",plan.optString("plan_name")).put("amount",plan.optDouble("monthly_amount"))
                        .put("company",current.companyName).put("seller",current.collectorName).put("date",LocalDate.now().toString())
                    runOnUiThread { receipt=r; status.text="Proposta enviada. Aguardando confirmação do escritório."; submit.isEnabled=true; printSellerReceipt(r) }
                } catch(e:Exception) { runOnUiThread { status.text=e.message ?: "Falha ao enviar proposta."; submit.isEnabled=true } }
            }
        }
    }

    private fun printSellerReceipt(data:org.json.JSONObject) {
        val esc:(String)->String={ Html.escapeHtml(it) }
        fun page(label:String):String {
            return "<section style='page-break-after:always;font-family:Arial;padding:24px;color:#122b3d'>" +
                "<h2 style='text-align:center;color:#0d334b'>APIPAX</h2><h3 style='text-align:center'>PROPOSTA DE ADESÃO</h3>" +
                "<p style='border:1px solid #b45309;padding:8px;text-align:center;color:#92400e'><b>PENDENTE DE CONFIRMAÇÃO PELO ESCRITÓRIO</b></p>" +
                "<p><b>Via:</b> " + label + "</p><p><b>Empresa:</b> " + esc(data.optString("company")) + "</p>" +
                "<p><b>Vendedor:</b> " + esc(data.optString("seller")) + "</p><p><b>Cliente:</b> " + esc(data.optString("customer")) + "</p>" +
                "<p><b>CPF:</b> " + esc(data.optString("cpf")) + " &nbsp; <b>Telefone:</b> " + esc(data.optString("phone")) + "</p>" +
                "<p><b>Plano:</b> " + esc(data.optString("plan")) + " &nbsp; <b>Mensalidade:</b> R$ " + data.optDouble("amount") + "</p>" +
                "<p><b>Data:</b> " + esc(data.optString("date")) + "</p><p><b>Protocolo:</b> " + esc(data.optString("id")) + "</p>" +
                "<div style='margin-top:70px;border-top:1px solid #122b3d;padding-top:8px;text-align:center'>Assinatura do cliente</div>" +
                "<p style='font-size:11px;text-align:center'>Comprovante de solicitação. Não substitui contrato confirmado nem recibo de pagamento.</p></section>"
        }
        val web=WebView(this)
        web.webViewClient=object:WebViewClient(){
            override fun onPageFinished(view:WebView,url:String){
                val manager=getSystemService(PRINT_SERVICE) as PrintManager
                manager.print("APIPAX-Proposta",view.createPrintDocumentAdapter("APIPAX-Proposta"),android.print.PrintAttributes.Builder().build())
                frame.removeView(view)
            }
        }
        frame.addView(web,FrameLayout.LayoutParams(1,1))
        web.loadDataWithBaseURL(null,"<html><body>"+page("CLIENTE")+page("ESCRITÓRIO")+"</body></html>","text/HTML","UTF-8",null)
    }

    private fun showHome() {
        if (session?.role == "seller") { showSellerHome(); return }
        currentScreen = Screen.HOME
        setupFrame()
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(18))
        }
        frame.addView(shell, FrameLayout.LayoutParams(-1, -1))
        val header = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        shell.addView(header)
        addWordmark(header, 29f)
        addText(header, session?.companyName ?: "Empresa", 14f, MUTED, false, 0, 2, 0, 2)
        addText(header, "Olá, ${session?.collectorName ?: "Cobrador"}", 22f, INK, true, 0, 22, 0, 4)
        addText(header, "Sua área de trabalho está pronta.", 14f, MUTED, false, 0, 0, 0, 18)

        val content = card()
        shell.addView(content, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(6); bottomMargin = dp(14) })
        addText(content, "APIPAX Cobrador", 19f, INK, true, 0, 0, 0, 8)
        addText(content, "A navegação será apresentada em telas próprias, sem uma página longa. As áreas operacionais serão organizadas conforme as referências visuais do aplicativo.", 14f, MUTED, false, 0, 0, 0, 12)
        val sync = secondaryButton("Sincronizar agora")
        content.addView(sync, buttonParams(48))
        sync.setOnClickListener {
            if (session != null && hasLocationPermissions() && trackingConsentAccepted()) {
                try { LocationTrackingService.syncPending(this) } catch (_: Exception) {}
            }
        }
        val refresh = SwipeRefreshLayout(this).apply {
            setOnRefreshListener {
                if (session != null && hasLocationPermissions() && trackingConsentAccepted()) {
                    try { LocationTrackingService.syncPending(this@MainActivity) } catch (_: Exception) {}
                }
                postDelayed({ isRefreshing = false }, 900)
            }
        }
        // O gesto de atualizar fica restrito ao painel atual, não envolve o login nem a tela de boas-vindas.
        val panelText = TextView(this).apply {
            text = "Puxe para baixo para sincronizar os dados."
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(MUTED)
        }
        refresh.addView(panelText)
        shell.addView(refresh, LinearLayout.LayoutParams(-1, dp(48)))
    }

    // Cada etapa ocupa a tela inteira. O conteúdo fica centralizado e só permite
    // rolagem interna em aparelhos muito baixos ou quando o teclado está aberto.
    private fun centeredPage(): LinearLayout {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(18), dp(22), dp(18))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            addView(page, FrameLayout.LayoutParams(-1, -1))
        }
        frame.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        return page
    }

    private fun pageParams() = LinearLayout.LayoutParams(
        minOf(resources.displayMetrics.widthPixels - dp(44), dp(440)), -2
    ).apply {
        gravity = Gravity.CENTER
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(24), dp(26), dp(24), dp(24))
        background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), LINE)
        }
        elevation = dp(3).toFloat()
    }

    private fun addWordmark(parent: LinearLayout, size: Float, light: Boolean = false) {
        val word = SpannableString("APIPAX")
        word.setSpan(ForegroundColorSpan(if (light) Color.WHITE else NAVY), 0, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        word.setSpan(ForegroundColorSpan(MINT), 3, 6, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val mark = TextView(this).apply {
            text = word
            textSize = size
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            letterSpacing = -0.035f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(8))
        }
        parent.addView(mark, LinearLayout.LayoutParams(-1, -2))
    }

    private fun addText(parent: LinearLayout, value: String, size: Float, color: Int, bold: Boolean,
                        left: Int, top: Int, right: Int, bottom: Int): TextView {
        val view = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, 0, 0)
        }
        parent.addView(view, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(dp(left), dp(top), dp(right), dp(bottom))
        })
        return view
    }

    private fun input(hintText: String, type: Int) = EditText(this).apply {
        hint = hintText
        inputType = type
        textSize = 15f
        isSingleLine = true
        setTextColor(INK)
        setHintTextColor(MUTED)
        setPadding(dp(14), 0, dp(14), 0)
        background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(10).toFloat()
            setStroke(dp(1), LINE)
        }
    }

    private fun fieldParams() = LinearLayout.LayoutParams(-1, dp(54)).apply { bottomMargin = dp(12) }

    private fun primaryButton(label: String) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            setColor(TEAL)
            cornerRadius = dp(12).toFloat()
        }
        backgroundTintList = null
        minHeight = dp(54)
        minimumHeight = dp(54)
        minimumWidth = dp(120)
        setPadding(dp(18), dp(12), dp(18), dp(12))
        stateListAnimator = null
        elevation = dp(2).toFloat()
    }

    private fun secondaryButton(label: String) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        setTextColor(NAVY)
        background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), LINE)
        }
        backgroundTintList = null
        minHeight = dp(48)
        minimumHeight = dp(48)
        minimumWidth = dp(120)
        setPadding(dp(16), dp(10), dp(16), dp(10))
        stateListAnimator = null
    }

    private fun buttonParams(height: Int) = LinearLayout.LayoutParams(-1, dp(height)).apply { topMargin = dp(4) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun trackingConsentAccepted() = getPreferences(MODE_PRIVATE).getBoolean("tracking_consent_accepted", false)

    private fun saveTrackingConsent() {
        getPreferences(MODE_PRIVATE).edit().putBoolean("tracking_consent_accepted", true).apply()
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

    private fun sessionJson(s: CollectorSession) = JSONObject()
        .put("access", s.accessToken).put("refresh", s.refreshToken).put("expires", s.expiresAt)
        .put("user", s.userId).put("org", s.organizationId).put("collector_name", s.collectorName)
        .put("company_name", s.companyName).put("role", s.role).toString()

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }

    companion object {
        private val NAVY = Color.rgb(13, 51, 75)
        private val TEAL = Color.rgb(20, 139, 130)
        private val BLUE = Color.rgb(18, 107, 112)
        private val MINT = Color.rgb(103, 224, 193)
        private val INK = Color.rgb(18, 43, 61)
        private val MUTED = Color.rgb(113, 129, 141)
        private val BG = Color.rgb(241, 246, 247)
        private val LINE = Color.rgb(220, 231, 235)
    }
}
