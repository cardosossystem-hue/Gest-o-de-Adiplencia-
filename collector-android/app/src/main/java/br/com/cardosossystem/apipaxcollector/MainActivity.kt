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
import android.widget.Switch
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

    private enum class Screen { LOGIN, WELCOME, CONSENT, HOME, COLLECTIONS, MODULE }

    // Mantém sessão e tela apenas durante recriações de configuração (ex.: rotação).
    // Diferente de salvar em disco/Bundle, este objeto não sobrevive ao encerramento do processo.
    private var activeModule: String = "Rota"
    private data class RetainedUiState(val session: CollectorSession, val screen: Screen, val module: String)

    override fun onRetainCustomNonConfigurationInstance(): Any? {
        val activeSession = session ?: return null
        return RetainedUiState(activeSession, currentScreen, activeModule)
    }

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

        val retained = lastCustomNonConfigurationInstance as? RetainedUiState
        if (retained != null) {
            // Rotação ou outra mudança de configuração: restaura a sessão autenticada
            // e reabre exatamente a tela anterior, sem interromper a jornada GPS.
            session = retained.session
            currentScreen = retained.screen
            when (retained.screen) {
                Screen.LOGIN -> showLogin()
                Screen.WELCOME -> showWelcome()
                Screen.CONSENT -> showConsent()
                Screen.HOME -> if (session?.role == "seller") showSellerHome() else showHome()
                Screen.COLLECTIONS -> showCollections()
                Screen.MODULE -> if (retained.module == "Configurações") showPrinterSettings() else showModule(retained.module)
            }
        } else {
            // Abertura real do aplicativo (inclusive após encerramento do processo):
            // exige novo login e encerra eventual jornada anterior.
            stopService(Intent(this, LocationTrackingService::class.java))
            session = null
            showLogin()
        }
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
                        // Após autenticar, seguir direto para os termos (primeiro acesso)
                        // ou para o painel operacional. Não parar em tela intermediária.
                        if (newSession.role == "collector" && !trackingConsentAccepted()) {
                            showConsent()
                        } else {
                            showHome()
                        }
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

        // Boas-vindas enxutas: uma única marca APIPAX, identificação do usuário
        // e da empresa, sem repetir o painel operacional nesta mesma tela.
        val page = centeredPage()
        val panel = card().apply {
            setPadding(dp(28), dp(34), dp(28), dp(28))
        }
        page.addView(panel, pageParams())

        addWordmark(panel, 38f)
        addText(panel, "ACESSO MÓVEL DA EMPRESA", 10f, TEAL, true, 0, 10, 0, 22).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.10f
        }
        addText(panel, if (session?.role == "seller") "BEM-VINDO À ÁREA DO VENDEDOR" else "SEJA BEM-VINDO", 17f, INK, true, 0, 0, 0, 18).apply {
            gravity = Gravity.CENTER
        }
        addText(panel, session?.collectorName ?: "Colaborador", 17f, TEAL, true, 0, 0, 0, 8).apply {
            gravity = Gravity.CENTER
        }
        addText(panel, session?.companyName ?: "Empresa vinculada", 14f, MUTED, false, 0, 0, 0, 22).apply {
            gravity = Gravity.CENTER
        }
        addText(panel, "Seu acesso ao APIPAX está pronto. Continue para abrir sua área de trabalho.", 13f, MUTED, false, 4, 0, 4, 22).apply {
            gravity = Gravity.CENTER
            setLineSpacing(dp(3).toFloat(), 1f)
        }

        val continueButton = primaryButton("ACESSAR ÁREA DE TRABALHO")
        panel.addView(continueButton, buttonParams(54))
        continueButton.setOnClickListener {
            if (session?.role == "collector" && !trackingConsentAccepted()) {
                showConsent()
            } else {
                if (session?.role == "collector" && hasLocationPermissions()) {
                    getPreferences(MODE_PRIVATE).edit().putBoolean("tracking_enabled", true).apply()
                    try { LocationTrackingService.start(this) } catch (_: Exception) {}
                }
                showHome()
            }
        }

        addText(panel, "VERSÃO ${BuildConfig.VERSION_NAME}", 10f, MUTED, true, 0, 20, 0, 6).apply {
            gravity = Gravity.CENTER
        }
        addText(panel, "CardososSystem", 11f, MUTED, false, 0, 0, 0, 0).apply {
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

    private fun showNewContract() {
        val current = session
        if (current == null || current.role != "collector") {
            android.widget.Toast.makeText(this, "Apenas cobradores ativos podem formalizar contratos.", android.widget.Toast.LENGTH_LONG).show()
            showHome()
            return
        }
        currentScreen = Screen.MODULE
        setupFrame()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        frame.addView(root, FrameLayout.LayoutParams(-1, -1))
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(NAVY, BLUE, TEAL)
            )
        }
        root.addView(header, LinearLayout.LayoutParams(-1, dp(68)))
        val backTop = Button(this).apply {
            text = "‹"; textSize = 30f; isAllCaps = false
            setTextColor(Color.WHITE)
            backgroundTintList = android.content.res.ColorStateList.valueOf(TEAL)
            elevation = dp(2).toFloat()
        }
        header.addView(backTop, LinearLayout.LayoutParams(dp(48), dp(46)))
        backTop.setOnClickListener { showHome() }
        val headerBrand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        header.addView(headerBrand, LinearLayout.LayoutParams(0, -2, 1f))
        addWordmark(headerBrand, 21f, true)
        addText(headerBrand, "NOVO CONTRATO", 10f, MINT, true, 0, 1, 0, 0)
        val scroll = ScrollView(this).apply { isFillViewport = true }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val panel = card()
        scroll.addView(panel)
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(15))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(NAVY, BLUE, TEAL)
            ).apply { cornerRadius = dp(16).toFloat() }
        }
        panel.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        addText(hero, "✦  APIPAX", 12f, MINT, true, 0, 0, 0, 5)
        addText(hero, "Cadastro direto pelo cobrador", 21f, Color.WHITE, true, 0, 0, 0, 7)
        addText(hero, "O contrato será registrado imediatamente na empresa, com número próprio e 12 mensalidades geradas automaticamente.", 13f, Color.rgb(225, 242, 242), false, 0, 0, 0, 0)
        fun sectionTitle(label: String, accent: Int) {
            val strip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(11), dp(9), dp(11), dp(9))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(android.graphics.Color.rgb(239, 247, 247))
                    cornerRadius = dp(9).toFloat()
                    setStroke(dp(1), accent)
                }
            }
            val marker = android.view.View(this).apply { setBackgroundColor(accent) }
            strip.addView(marker, LinearLayout.LayoutParams(dp(4), dp(22)).apply { rightMargin = dp(9) })
            addText(strip, label, 10f, accent, true, 0, 0, 0, 0)
            panel.addView(strip, LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(12); bottomMargin = dp(6)
            })
        }

        val name=input("Nome completo", android.text.InputType.TYPE_CLASS_TEXT)
        val cpf=input("CPF (11 números)", android.text.InputType.TYPE_CLASS_NUMBER)
        val rg=input("RG", android.text.InputType.TYPE_CLASS_TEXT)
        val birth=input("Nascimento AAAA-MM-DD (opcional)", android.text.InputType.TYPE_CLASS_DATETIME)
        val phone=input("Telefone / WhatsApp", android.text.InputType.TYPE_CLASS_PHONE)
        val email=input("E-mail (opcional)", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val address=input("Logradouro", android.text.InputType.TYPE_CLASS_TEXT)
        val number=input("Número", android.text.InputType.TYPE_CLASS_TEXT)
        val complement=input("Complemento (opcional)", android.text.InputType.TYPE_CLASS_TEXT)
        val neighborhood=input("Bairro", android.text.InputType.TYPE_CLASS_TEXT)
        val city=input("Cidade", android.text.InputType.TYPE_CLASS_TEXT)
        val state=input("UF", android.text.InputType.TYPE_CLASS_TEXT)
        val postal=input("CEP (8 números)", android.text.InputType.TYPE_CLASS_NUMBER)
        listOf(
            "DADOS DO TITULAR" to listOf("NOME COMPLETO *" to name,"CPF *" to cpf,"RG" to rg,"NASCIMENTO" to birth,"TELEFONE *" to phone,"E-MAIL" to email),
            "ENDEREÇO" to listOf("LOGRADOURO *" to address,"NÚMERO *" to number,"COMPLEMENTO" to complement,"BAIRRO *" to neighborhood,"CIDADE *" to city,"UF" to state,"CEP *" to postal)
        ).forEach { section ->
            sectionTitle(section.first, if (section.first == "DADOS DO TITULAR") BLUE else TEAL)
            section.second.forEach { cardField(panel,it.first,it.second) }
        }
        sectionTitle("CONDIÇÕES DO CONTRATO", NAVY)
        val planSpinner=Spinner(this)
        panel.addView(planSpinner,LinearLayout.LayoutParams(-1,dp(52)))
        var plans:List<org.json.JSONObject> = emptyList()
        sectionTitle("DEPENDENTES DO PLANO", TEAL)
        addText(panel,"Adicione os familiares conforme o limite permitido pelo plano selecionado.",12f,MUTED,false,0,0,0,6)
        val dependentRowsContainer=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        panel.addView(dependentRowsContainer,LinearLayout.LayoutParams(-1,-2))
        val dependentFields=mutableListOf<List<EditText>>()
        val addDependent=secondaryButton("+ ADICIONAR DEPENDENTE")
        panel.addView(addDependent,buttonParams(46))
        addDependent.isEnabled=false
        addDependent.setOnClickListener {
            val selected=plans.getOrNull(planSpinner.selectedItemPosition)
            val limit=selected?.optInt("max_dependents",0) ?: 0
            if(dependentFields.size>=limit) {
                android.widget.Toast.makeText(this,"O plano selecionado permite até $limit dependente(s).",android.widget.Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val row=LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL
                setPadding(dp(12),dp(10),dp(12),dp(10))
                background=android.graphics.drawable.GradientDrawable().apply {
                    setColor(android.graphics.Color.rgb(244,248,248))
                    cornerRadius=dp(12).toFloat()
                    setStroke(dp(1),android.graphics.Color.rgb(218,230,230))
                }
            }
            val depName=input("Nome completo do dependente",android.text.InputType.TYPE_CLASS_TEXT)
            val depCpf=input("CPF (opcional)",android.text.InputType.TYPE_CLASS_NUMBER)
            val depRg=input("RG (opcional)",android.text.InputType.TYPE_CLASS_TEXT)
            val depBirth=input("Nascimento AAAA-MM-DD (opcional)",android.text.InputType.TYPE_CLASS_DATETIME)
            val depRelationship=input("Parentesco (ex.: cônjuge, filho)",android.text.InputType.TYPE_CLASS_TEXT)
            listOf("NOME *" to depName,"CPF" to depCpf,"RG" to depRg,"NASCIMENTO" to depBirth,"PARENTESCO *" to depRelationship).forEach { cardField(row,it.first,it.second) }
            val remove=secondaryButton("REMOVER DEPENDENTE")
            row.addView(remove,buttonParams(42))
            dependentRowsContainer.addView(row,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(8) })
            val fields=listOf(depName,depCpf,depRg,depBirth,depRelationship)
            dependentFields.add(fields)
            remove.setOnClickListener {
                dependentRowsContainer.removeView(row)
                dependentFields.remove(fields)
            }
        }
        planSpinner.onItemSelectedListener=object:android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent:android.widget.AdapterView<*>?) { addDependent.isEnabled=false }
            override fun onItemSelected(parent:android.widget.AdapterView<*>?,view:android.view.View?,position:Int,id:Long) {
                val limit=plans.getOrNull(position)?.optInt("max_dependents",0) ?: 0
                addDependent.isEnabled=limit>dependentFields.size
                addDependent.contentDescription="Adicionar dependente. Limite: $limit"
            }
        }
        val fee=input("Taxa de adesão (R$)", android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL).apply { setText("0,00") }
        val contractDate=input("Data do contrato AAAA-MM-DD", android.text.InputType.TYPE_CLASS_DATETIME).apply { setText(LocalDate.now().toString()) }
        val firstDue=input("Primeiro vencimento AAAA-MM-DD", android.text.InputType.TYPE_CLASS_DATETIME).apply { setText(LocalDate.now().plusMonths(1).toString()) }
        cardField(panel,"TAXA DE ADESÃO",fee)
        cardField(panel,"DATA DO CONTRATO *",contractDate)
        cardField(panel,"PRIMEIRO VENCIMENTO *",firstDue)
        addText(panel,"FORMA DE PAGAMENTO",10f,MUTED,true,0,10,0,5)
        val methods=listOf("Pix","Carnê","Escritório","Cobrador")
        val method=Spinner(this)
        method.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,methods)
        panel.addView(method,LinearLayout.LayoutParams(-1,dp(52)))
        val status=addText(panel,"Carregando planos ativos da empresa...",12f,MUTED,false,0,12,0,8)
        val submit=primaryButton("FORMALIZAR CONTRATO")
        panel.addView(submit,buttonParams(54))
        executor.execute {
            try {
                val loaded=SupabaseApi.getSellerPlans(current)
                runOnUiThread {
                    plans=loaded
                    planSpinner.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,plans.map {
                        it.optString("plan_name")+" · "+java.text.NumberFormat.getCurrencyInstance(java.util.Locale("pt","BR")).format(it.optDouble("monthly_amount"))
                    })
                    status.text=if(plans.isEmpty()) "A empresa não possui planos ativos com preço configurado." else "Confira os dados antes de formalizar."
                    submit.isEnabled=plans.isNotEmpty()
                }
            } catch(e:Exception) { runOnUiThread { status.text=e.message ?: "Falha ao carregar planos."; submit.isEnabled=false } }
        }
        submit.setOnClickListener {
            val plan=plans.getOrNull(planSpinner.selectedItemPosition)
            if(plan==null) { status.text="Selecione um plano ativo."; return@setOnClickListener }
            if(dependentFields.size>plan.optInt("max_dependents",0)) { status.text="O plano permite até ${plan.optInt("max_dependents",0)} dependente(s). Remova o excedente."; return@setOnClickListener }
            val required=listOf(name,cpf,phone,address,number,neighborhood,city,postal,contractDate,firstDue)
            if(required.any { it.text.toString().trim().isBlank() }) { status.text="Preencha todos os campos obrigatórios."; return@setOnClickListener }
            val cpfDigits=cpf.text.toString().filter { it.isDigit() }
            if(cpfDigits.length!=11) { status.text="O CPF deve conter 11 números."; return@setOnClickListener }
            if(postal.text.toString().filter { it.isDigit() }.length!=8) { status.text="O CEP deve conter 8 números."; return@setOnClickListener }
            val start=runCatching { LocalDate.parse(contractDate.text.toString().trim()) }.getOrNull()
            val due=runCatching { LocalDate.parse(firstDue.text.toString().trim()) }.getOrNull()
            if(start==null || due==null || due.isBefore(start)) { status.text="Confira as datas. O vencimento não pode anteceder o contrato."; return@setOnClickListener }
            val born=birth.text.toString().trim()
            if(born.isNotBlank() && runCatching { LocalDate.parse(born) }.isFailure) { status.text="Data de nascimento inválida."; return@setOnClickListener }
            val customer=org.json.JSONObject()
                .put("full_name",name.text.toString().trim())
                .put("cpf",cpfDigits).put("rg",rg.text.toString().trim())
                .put("birth_date",born).put("phone",phone.text.toString().trim())
                .put("email",email.text.toString().trim())
                .put("address_line",address.text.toString().trim()).put("address_number",number.text.toString().trim())
                .put("complement",complement.text.toString().trim())
                .put("neighborhood",neighborhood.text.toString().trim().uppercase())
                .put("city",city.text.toString().trim().uppercase()).put("state",state.text.toString().trim().uppercase())
                .put("postal_code",postal.text.toString().filter { it.isDigit() })
            val amount=fee.text.toString().trim().replace(".","").replace(",",".").toDoubleOrNull() ?: 0.0
            val selectedPaymentMethod=methods[method.selectedItemPosition]
            submit.isEnabled=false
            status.text="Validando empresa, CPF e plano..."
            executor.execute {
                try {
                    val dependentPayload=org.json.JSONArray()
                    dependentFields.forEach { fields ->
                        val depName=fields[0].text.toString().trim()
                        val depCpf=fields[1].text.toString().filter { it.isDigit() }
                        val depBirth=fields[3].text.toString().trim()
                        val relationship=fields[4].text.toString().trim()
                        if(depName.isBlank() || relationship.isBlank()) throw IllegalArgumentException("Preencha nome e parentesco de cada dependente.")
                        if(depCpf.isNotBlank() && depCpf.length!=11) throw IllegalArgumentException("O CPF do dependente deve conter 11 números.")
                        if(depBirth.isNotBlank() && runCatching { LocalDate.parse(depBirth) }.isFailure) throw IllegalArgumentException("Data de nascimento do dependente inválida.")
                        dependentPayload.put(org.json.JSONObject()
                            .put("full_name",depName).put("cpf",depCpf)
                            .put("rg",fields[2].text.toString().trim())
                            .put("birth_date",depBirth).put("relationship",relationship))
                    }
                    val result=SupabaseApi.createCollectorContract(current,customer,plan.optString("plan_code"),amount,start.toString(),due.toString(),selectedPaymentMethod,dependentPayload)
                    val contractNumber=result.optLong("contract_number")
                    val contractPrint=org.json.JSONObject()
                        .put("contract_number",contractNumber).put("company",current.companyName)
                        .put("collector",current.collectorName).put("date",start.toString())
                        .put("customer",customer).put("plan",plan.optString("plan_name"))
                        .put("plan_code",plan.optString("plan_code")).put("plan_terms",plan.optString("benefits"))
                        .put("monthly_amount",result.optDouble("monthly_amount")).put("adhesion_fee",amount)
                        .put("first_due",due.toString()).put("payment_method",selectedPaymentMethod)
                        .put("dependents",dependentPayload)
                    runOnUiThread {
                        status.text="CONTRATO Nº $contractNumber FORMALIZADO!\n12 mensalidades e ${result.optInt("dependents_created")} dependente(s) registrados. Plano: ${plan.optString("plan_name")}. Valor mensal: "+java.text.NumberFormat.getCurrencyInstance(java.util.Locale("pt","BR")).format(result.optDouble("monthly_amount"))+". Situação inicial: Em carência."
                        submit.text="CONTRATO REGISTRADO"
                        submit.isEnabled=false
                        android.widget.Toast.makeText(this,"Contrato nº $contractNumber criado com sucesso.",android.widget.Toast.LENGTH_LONG).show()
                        printCollectorContract(contractPrint)
                    }
                } catch(e:Exception) {
                    runOnUiThread { status.text=e.message ?: "Não foi possível formalizar o contrato."; submit.isEnabled=true }
                }
            }
        }
    }

    private fun printCollectorContract(data: org.json.JSONObject) {
        val esc: (String) -> String = { Html.escapeHtml(it) }
        val customer = data.optJSONObject("customer") ?: org.json.JSONObject()
        val dependents = data.optJSONArray("dependents") ?: org.json.JSONArray()
        val money = java.text.NumberFormat.getCurrencyInstance(java.util.Locale("pt","BR"))
        val dependentHtml = (0 until dependents.length()).joinToString("") { i ->
            val d = dependents.getJSONObject(i)
            "<tr><td>${esc(d.optString("full_name"))}</td><td>${esc(d.optString("relationship"))}</td><td>${esc(d.optString("cpf"))}</td></tr>"
        }.ifBlank { "<tr><td colspan='3'>Nenhum dependente incluído.</td></tr>" }
        fun page(copy: String): String {
            return "<section style='page-break-after:always;font-family:Arial,sans-serif;color:#122b3d;padding:26px'>" +
                "<header style='border-bottom:4px solid #148b82;padding-bottom:12px'><h1 style='color:#0d334b;margin:0'>APIPAX</h1><small>GESTÃO EMPRESARIAL · ${esc(data.optString("company"))}</small></header>" +
                "<h2 style='text-align:center;margin:22px 0 4px'>FICHA DE ADESÃO E CONTRATO</h2><p style='text-align:center;color:#148b82;font-weight:bold'>CONTRATO Nº ${data.optLong("contract_number")}</p>" +
                "<p style='text-align:right;font-size:12px'>Via: ${esc(copy)} · Data: ${esc(data.optString("date"))}</p>" +
                "<h3>1. TITULAR</h3><p><b>Nome:</b> ${esc(customer.optString("full_name"))}<br><b>CPF:</b> ${esc(customer.optString("cpf"))} &nbsp; <b>RG:</b> ${esc(customer.optString("rg"))}<br><b>Nascimento:</b> ${esc(customer.optString("birth_date"))}<br><b>Telefone:</b> ${esc(customer.optString("phone"))} &nbsp; <b>E-mail:</b> ${esc(customer.optString("email"))}<br><b>Endereço:</b> ${esc(customer.optString("address_line"))}, ${esc(customer.optString("address_number"))} ${esc(customer.optString("complement"))}<br><b>Bairro:</b> ${esc(customer.optString("neighborhood"))} &nbsp; <b>Cidade/UF:</b> ${esc(customer.optString("city"))}/${esc(customer.optString("state"))} &nbsp; <b>CEP:</b> ${esc(customer.optString("postal_code"))}</p>" +
                "<h3>2. PLANO CONTRATADO</h3><p><b>Plano:</b> ${esc(data.optString("plan"))} (${esc(data.optString("plan_code"))})<br><b>Mensalidade:</b> ${money.format(data.optDouble("monthly_amount"))}<br><b>Adesão:</b> ${money.format(data.optDouble("adhesion_fee"))}<br><b>Primeiro vencimento:</b> ${esc(data.optString("first_due"))}<br><b>Forma de pagamento informada:</b> ${esc(data.optString("payment_method"))}<br><b>Condições/benefícios cadastrados:</b> ${esc(data.optString("plan_terms"))}</p>" +
                "<h3>3. DEPENDENTES</h3><table style='width:100%;border-collapse:collapse' border='1' cellpadding='6'><tr><th>Nome</th><th>Parentesco</th><th>CPF</th></tr>$dependentHtml</table>" +
                "<h3>4. CIÊNCIA SOBRE A CARÊNCIA</h3><p>A carência somente será encerrada quando forem cumpridas simultaneamente as condições previstas no sistema: 90 dias contados do pagamento da primeira mensalidade e quitação das três primeiras mensalidades. Até lá, o contrato permanece em carência, conforme as regras do plano e da empresa.</p>" +
                "<p>Este documento registra os dados da adesão e do plano selecionado. As condições integrais são aquelas formalmente aprovadas e disponibilizadas pela empresa contratante.</p>" +
                "<p><b>Responsável pelo cadastro:</b> ${esc(data.optString("collector"))}</p>" +
                "<div style='display:flex;gap:28px;margin-top:68px'><div style='flex:1;border-top:1px solid #122b3d;text-align:center;padding-top:8px'>Assinatura do titular</div><div style='flex:1;border-top:1px solid #122b3d;text-align:center;padding-top:8px'>Assinatura do representante</div></div>" +
                "<p style='font-size:10px;color:#64748b;margin-top:28px;text-align:center'>APIPAX · Documento de adesão · Guarde esta via.</p></section>"
        }
        val web = WebView(this)
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                val manager = getSystemService(PRINT_SERVICE) as PrintManager
                manager.print("APIPAX-Contrato-${data.optLong("contract_number")}", view.createPrintDocumentAdapter("APIPAX-Contrato"), android.print.PrintAttributes.Builder().build())
                frame.removeView(view)
            }
        }
        frame.addView(web, FrameLayout.LayoutParams(1,1))
        web.loadDataWithBaseURL(null, "<html><body>" + page("CLIENTE") + page("EMPRESA") + "</body></html>", "text/HTML", "UTF-8", null)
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


    private fun showPrinterSettings() {
        currentScreen = Screen.MODULE
        activeModule = "Configurações"
        setupFrame()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        frame.addView(root, FrameLayout.LayoutParams(-1, -1))
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(8)); setBackgroundColor(NAVY) }
        root.addView(header, LinearLayout.LayoutParams(-1, dp(62)))
        val back = Button(this).apply { text = "‹"; textSize = 28f; isAllCaps = false; setTextColor(Color.WHITE); backgroundTintList = android.content.res.ColorStateList.valueOf(BLUE) }
        header.addView(back, LinearLayout.LayoutParams(dp(48), dp(44)))
        addText(header, "Configurações", 19f, Color.WHITE, true, 0, 0, 0, 0)
        back.setOnClickListener { showHome() }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(18), dp(18), dp(24)) }
        scroll.addView(body)
        addText(body, "IMPRESSORA TÉRMICA BLUETOOTH", 11f, TEAL, true, 0, 0, 0, 6)
        addText(body, "Selecione uma impressora já pareada nas configurações Bluetooth do Android. A escolha fica salva neste aparelho.", 13f, MUTED, false, 0, 0, 0, 12)
        val prefs = getSharedPreferences("apipax_printer", MODE_PRIVATE)
        val selected = addText(body, prefs.getString("printer_name", null)?.let { "Impressora padrão: " + it } ?: "Nenhuma impressora padrão selecionada.", 14f, INK, true, 0, 0, 0, 10)
        val pair = primaryButton("BUSCAR IMPRESSORAS PAREADAS")
        body.addView(pair, buttonParams(52))
        addText(body, "LARGURA DO PAPEL", 10f, MUTED, true, 0, 14, 0, 5)
        val width = Spinner(this)
        width.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, listOf("58 mm · 32 caracteres", "80 mm · 48 caracteres"))
        width.setSelection(if (prefs.getInt("width", 32) == 48) 1 else 0)
        body.addView(width, LinearLayout.LayoutParams(-1, dp(50)))
        addText(body, "QUANTIDADE DE VIAS", 10f, MUTED, true, 0, 12, 0, 5)
        val copies = Spinner(this)
        copies.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, listOf("1 via", "2 vias", "3 vias"))
        copies.setSelection((prefs.getInt("copies", 1) - 1).coerceIn(0, 2))
        body.addView(copies, LinearLayout.LayoutParams(-1, dp(50)))
        val logo = Switch(this).apply { text = "Incluir identificação APIPAX"; isChecked = prefs.getBoolean("logo", true); setTextColor(INK); textSize = 13f }
        body.addView(logo, LinearLayout.LayoutParams(-1, dp(52)))
        val accents = Switch(this).apply { text = "Usar caracteres acentuados"; isChecked = prefs.getBoolean("accents", true); setTextColor(INK); textSize = 13f }
        body.addView(accents, LinearLayout.LayoutParams(-1, dp(52)))
        val save = primaryButton("SALVAR CONFIGURAÇÕES")
        body.addView(save, buttonParams(52))
        val test = secondaryButton("IMPRIMIR COMPROVANTE DE TESTE")
        body.addView(test, buttonParams(48))
        val status = addText(body, "As configurações são armazenadas neste aparelho.", 12f, MUTED, false, 0, 12, 0, 8)
        save.setOnClickListener {
            prefs.edit().putInt("width", if (width.selectedItemPosition == 1) 48 else 32)
                .putInt("copies", copies.selectedItemPosition + 1)
                .putBoolean("logo", logo.isChecked).putBoolean("accents", accents.isChecked).apply()
            status.text = "Configurações da impressora salvas."
        }
        pair.setOnClickListener {
            if (android.os.Build.VERSION.SDK_INT >= 31 && checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT), 410)
                status.text = "Autorize o acesso Bluetooth e toque novamente."
                return@setOnClickListener
            }
            try {
                val adapter = getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter
                if (adapter == null) { status.text = "Este aparelho não possui Bluetooth."; return@setOnClickListener }
                if (!adapter.isEnabled) {
                    startActivity(Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE))
                    status.text = "Ative o Bluetooth e toque novamente."
                    return@setOnClickListener
                }
                val devices = adapter.bondedDevices.toList().sortedBy { it.name ?: it.address }
                if (devices.isEmpty()) { status.text = "Nenhum dispositivo pareado. Pareie a impressora nas configurações Bluetooth do Android."; return@setOnClickListener }
                val labels = devices.map { (it.name ?: "Impressora") + " · " + it.address }
                android.app.AlertDialog.Builder(this).setTitle("Selecione a impressora padrão")
                    .setItems(labels.toTypedArray()) { _, which ->
                        val device = devices[which]
                        prefs.edit().putString("printer_address", device.address).putString("printer_name", device.name ?: "Impressora Bluetooth").apply()
                        selected.text = "Impressora padrão: " + (device.name ?: "Impressora Bluetooth")
                        status.text = "Impressora selecionada neste aparelho."
                    }.setNegativeButton("Cancelar", null).show()
            } catch (e: SecurityException) { status.text = "Permissão Bluetooth necessária: " + (e.message ?: "acesso negado") }
        }
        test.setOnClickListener {
            val address = prefs.getString("printer_address", null)
            if (address.isNullOrBlank()) { status.text = "Selecione uma impressora antes do teste."; return@setOnClickListener }
            if (android.os.Build.VERSION.SDK_INT >= 31 && checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT), 410)
                status.text = "Autorize o acesso Bluetooth e tente novamente."
                return@setOnClickListener
            }
            test.isEnabled = false
            status.text = "Conectando à impressora..."
            executor.execute {
                try {
                    val adapter = getSystemService(android.bluetooth.BluetoothManager::class.java).adapter ?: throw IllegalStateException("Bluetooth indisponível.")
                    val device = adapter.getRemoteDevice(address)
                    val socket = device.createRfcommSocketToServiceRecord(java.util.UUID.fromString("00001101-0000-1000-8000-00805F9B34FB"))
                    adapter.cancelDiscovery()
                    socket.connect()
                    val out = socket.outputStream
                    val widthChars = prefs.getInt("width", 32)
                    val rule = "-".repeat(widthChars)
                    val text = buildString {
                        if (prefs.getBoolean("logo", true)) append("APIPAX\n")
                        append("TESTE DE IMPRESSAO\n").append(rule).append("\n")
                        append("Impressora configurada\n").append(java.time.LocalDateTime.now().toString().replace("T", " "))
                        append("\n").append(rule).append("\n\n\n")
                    }
                    out.write(byteArrayOf(0x1B, 0x40))
                    val charset = if (prefs.getBoolean("accents", true)) Charsets.UTF_8 else java.nio.charset.Charset.forName("CP437")
                    val copiesCount = prefs.getInt("copies", 1).coerceIn(1, 3)
                    repeat(copiesCount) { out.write(text.toByteArray(charset)) }
                    out.write(byteArrayOf(0x1D, 0x56, 0x00))
                    out.flush()
                    socket.close()
                    runOnUiThread { status.text = "Teste enviado à impressora."; test.isEnabled = true }
                } catch (e: Exception) {
                    runOnUiThread { status.text = "Falha no teste: " + (e.message ?: "não foi possível conectar"); test.isEnabled = true }
                }
            }
        }
    }

    private fun showHome() {
        if (session?.role == "seller") { showSellerHome(); return }
        currentScreen = Screen.HOME
        setupFrame()

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        frame.addView(root, FrameLayout.LayoutParams(-1, -1))

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(12))
            setBackgroundColor(NAVY)
        }
        root.addView(top, LinearLayout.LayoutParams(-1, dp(64)))
        val brand = TextView(this).apply {
            val word = SpannableString("APIPAX")
            word.setSpan(ForegroundColorSpan(Color.WHITE), 0, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            word.setSpan(ForegroundColorSpan(MINT), 3, 6, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text = word
            textSize = 25f
            letterSpacing = -0.035f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        top.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        val homeButton = Button(this).apply {
            text = "Início"
            isAllCaps = false
            textSize = 13f
            setTextColor(Color.WHITE)
            backgroundTintList = android.content.res.ColorStateList.valueOf(BLUE)
            minHeight = dp(40)
        }
        top.addView(homeButton, LinearLayout.LayoutParams(dp(82), dp(40)))
        val menuButton = Button(this).apply {
            text = "Menu"
            isAllCaps = false
            textSize = 13f
            setTextColor(Color.WHITE)
            backgroundTintList = android.content.res.ColorStateList.valueOf(BLUE)
            minHeight = dp(40)
        }
        top.addView(menuButton, LinearLayout.LayoutParams(dp(82), dp(40)).apply { leftMargin = dp(8) })

        val refresh = SwipeRefreshLayout(this)
        root.addView(refresh, LinearLayout.LayoutParams(-1, 0, 1f))
        val scroll = ScrollView(this).apply { isFillViewport = true }
        refresh.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(22))
        }
        scroll.addView(body)

        addText(body, session?.companyName ?: "Empresa", 13f, MUTED, false, 0, 0, 0, 4)
        addText(body, "Olá, ${session?.collectorName ?: "Cobrador"}", 21f, INK, true, 0, 12, 0, 3)
        addText(body, "Sua área de trabalho está pronta.", 14f, MUTED, false, 0, 0, 0, 14)

        val stats = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        body.addView(stats, LinearLayout.LayoutParams(-1, dp(118)).apply { bottomMargin = dp(12) })
        val statItems = listOf(
            Triple("—", "Em atraso", RED),
            Triple("—", "A vencer", ORANGE),
            Triple("—", "Em dia", TEAL)
        )
        val statValues = mutableListOf<TextView>()
        statItems.forEach { item ->
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), LINE)
                }
                elevation = dp(2).toFloat()
            }
            stats.addView(tile, LinearLayout.LayoutParams(0, -1, 1f).apply {
                leftMargin = dp(4); rightMargin = dp(4)
            })
            val dot = TextView(this).apply {
                text = "●"
                textSize = 25f
                setTextColor(item.third)
                gravity = Gravity.CENTER
            }
            tile.addView(dot)
            val statValue = addText(tile, item.first, 21f, INK, true, 0, 2, 0, 0)
            statValue.gravity = Gravity.CENTER
            statValues.add(statValue)
            addText(tile, item.second, 11f, MUTED, false, 0, 1, 0, 0).gravity = Gravity.CENTER
        }
        executor.execute {
            try {
                val data = SupabaseApi.getCollectorPortfolio(session ?: return@execute)
                val installments = data.optJSONArray("installments") ?: org.json.JSONArray()
                val overdue = (0 until installments.length()).count { i ->
                    runCatching { LocalDate.parse(installments.getJSONObject(i).optString("due_date")).isBefore(LocalDate.now()) }.getOrDefault(false)
                }
                val upcoming = installments.length() - overdue
                val contracts = data.optJSONArray("contracts") ?: org.json.JSONArray()
                val onTime = (0 until contracts.length()).count { i ->
                    contracts.getJSONObject(i).optString("status").lowercase() in listOf("active", "ativo", "em_dia", "em dia")
                }
                runOnUiThread {
                    if (statValues.size == 3) {
                        statValues[0].text = overdue.toString()
                        statValues[1].text = upcoming.toString()
                        statValues[2].text = onTime.toString()
                    }
                }
            } catch (_: Exception) { }
        }

        val moduleTitle = addText(body, "ÁREAS DE TRABALHO", 11f, MUTED, true, 2, 8, 0, 8)
        moduleTitle.letterSpacing = 0.08f
        val modules = listOf(
            Triple("Cobranças", "Recebimentos e mensalidades", "💳"),
            Triple(if (session?.role == "collector") "Vender plano" else "Vendas",
                if (session?.role == "collector") "Oferecer planos e fechar contratos" else "Novas propostas de adesão", "📝"),
            Triple("Agendamentos", "Visitas e compromissos", "📅"),
            Triple("Recibos diversos", "Comprovantes e recibos", "🧾"),
            Triple("Meu caixa", "Recebimentos registrados", "💰"),
            Triple("Rota", "Bairros, clientes e visitas", "📍"),
            Triple("Consulta online", "Pesquisar clientes da sua rota", "🔎"),
            Triple("Configurações", "Impressora Bluetooth e preferências", "⚙️")
        )
        modules.forEachIndexed { index, item ->
            val button = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
                background = GradientDrawable().apply {
                    setColor(if (index == 0) NAVY else Color.WHITE)
                    cornerRadius = dp(13).toFloat()
                    setStroke(if (index == 0) 0 else dp(1), LINE)
                }
                elevation = dp(1).toFloat()
                isClickable = true
                isFocusable = true
            }
            body.addView(button, LinearLayout.LayoutParams(-1, dp(76)).apply { bottomMargin = dp(8) })
            val symbol = TextView(this).apply {
                text = item.third
                textSize = 25f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(if (index == 0) MINT else TEAL)
                gravity = Gravity.CENTER
            }
            button.addView(symbol, LinearLayout.LayoutParams(dp(48), -1))
            val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
            button.addView(labels, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(12) })
            addText(labels, item.first, 16f, if (index == 0) Color.WHITE else INK, true, 0, 0, 0, 2)
            addText(labels, item.second, 11f, if (index == 0) Color.rgb(211, 232, 237) else MUTED, false, 0, 0, 0, 0)
            button.setOnClickListener {
                when (item.first) {
                    "Cobranças" -> showCollections()
                    "Configurações" -> showPrinterSettings()
                    "Vendas" -> showSellerHome()
                    "Vender plano" -> showNewContract()
                    else -> showModule(item.first)
                }
            }
        }

        val sync = secondaryButton("Sincronizar dados")
        sync.setOnClickListener {
            val current = session
            if (current == null) {
                android.widget.Toast.makeText(this, "Sessão não encontrada. Entre novamente.", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                try {
                    LocationTrackingService.syncPending(this)
                    android.widget.Toast.makeText(this, "Sincronização solicitada.", android.widget.Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                    android.widget.Toast.makeText(this, "Não foi possível iniciar a sincronização agora.", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
        addText(body, "APIPAX · ${BuildConfig.VERSION_NAME} · CardososSystem", 10f, MUTED, false, 0, 14, 0, 4).gravity = Gravity.CENTER

        menuButton.setOnClickListener {
            val popup = android.widget.PopupMenu(this, menuButton)
            popup.menu.add("Início")
            popup.menu.add("Sincronizar dados")
            popup.menu.add("Configurações")
            popup.menu.add("Log de recebimentos")
            popup.menu.add("Impressoras Bluetooth")
            popup.menu.add("Sair da conta")
            popup.setOnMenuItemClickListener { item ->
                when (item.title.toString()) {
                    "Início" -> showHome()
                    "Sincronizar dados" -> sync.performClick()
                    "Configurações" -> showPrinterSettings()
                    "Log de recebimentos" -> showModule("Recibos diversos")
                    "Impressoras Bluetooth" -> showPrinterSettings()
                    "Sair da conta" -> {
                        SecureStore.remove(this, LocationTrackingService.SESSION_KEY)
                        session = null
                        stopService(Intent(this, LocationTrackingService::class.java))
                        showLogin()
                    }
                }
                true
            }
            popup.show()
        }
        homeButton.setOnClickListener { showHome() }

        refresh.setOnRefreshListener {
            try { LocationTrackingService.syncPending(this@MainActivity) } catch (_: Exception) {}
            executor.execute {
                try {
                    val data = SupabaseApi.getCollectorPortfolio(session ?: return@execute)
                    val installments = data.optJSONArray("installments") ?: org.json.JSONArray()
                    val overdue = (0 until installments.length()).count { i ->
                        runCatching { LocalDate.parse(installments.getJSONObject(i).optString("due_date")).isBefore(LocalDate.now()) }.getOrDefault(false)
                    }
                    val contracts = data.optJSONArray("contracts") ?: org.json.JSONArray()
                    val onTime = (0 until contracts.length()).count { i -> contracts.getJSONObject(i).optString("status").lowercase() in listOf("active", "ativo", "em_dia", "em dia") }
                    runOnUiThread {
                        if (statValues.size == 3) {
                            statValues[0].text = overdue.toString()
                            statValues[1].text = (installments.length() - overdue).toString()
                            statValues[2].text = onTime.toString()
                        }
                        refresh.isRefreshing = false
                    }
                } catch (_: Exception) { runOnUiThread { refresh.isRefreshing = false } }
            }
        }
    }

    private fun showModule(module: String) {
        activeModule = module
        currentScreen = Screen.MODULE
        if (module == "Vendas" && session?.role == "seller") { showSellerHome(); return }
        setupFrame()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        frame.addView(root, FrameLayout.LayoutParams(-1, -1))
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setBackgroundColor(NAVY)
        }
        root.addView(header, LinearLayout.LayoutParams(-1, dp(66)))
        val back = Button(this).apply {
            text = "‹"; textSize = 28f; isAllCaps = false; setTextColor(Color.WHITE)
            backgroundTintList = android.content.res.ColorStateList.valueOf(BLUE)
        }
        header.addView(back, LinearLayout.LayoutParams(dp(46), dp(44)))
        back.setOnClickListener { showHome() }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0) }
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        addWordmark(brand, 20f, true)
        addText(brand, module.uppercase(), 9f, MINT, true, 0, 1, 0, 0)
        val scroll = ScrollView(this).apply { isFillViewport = true }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(24)) }
        scroll.addView(body)
        addText(body, module, 22f, INK, true, 0, 0, 0, 4)
        addText(body, session?.companyName ?: "Empresa", 12f, MUTED, false, 0, 0, 0, 12)
        val status = addText(body, "Carregando dados da sua conta...", 12f, MUTED, false, 0, 0, 0, 12)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(list, LinearLayout.LayoutParams(-1, -2))
        val search = if (module == "Consulta online" || module == "Rota") input("Pesquisar cliente, bairro ou rua", InputType.TYPE_CLASS_TEXT) else null
        if (search != null) body.addView(search, fieldParams())
        val refresh = secondaryButton("ATUALIZAR DADOS")
        val closeCashButton = if (module == "Meu caixa") primaryButton("FECHAR CAIXA E CONFERIR JORNADA") else null
        if (closeCashButton != null) body.addView(closeCashButton, buttonParams(52))
        val expenseButton = if (module == "Meu caixa") secondaryButton("＋ REGISTRAR DESPESA") else null
        if (expenseButton != null) body.addView(expenseButton, buttonParams(48))
        fun addCard(title: String, detail: String, color: Int = INK, action: (() -> Unit)? = null) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(12).toFloat(); setStroke(dp(1), LINE) }
                elevation = dp(1).toFloat()
                if (action != null) { isClickable = true; isFocusable = true }
            }
            list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            addText(card, title, 15f, color, true, 0, 0, 0, 4)
            addText(card, detail, 12f, MUTED, false, 0, 0, 0, 0)
            if (action != null) card.setOnClickListener { action() }
        }
        val visits = mutableListOf<org.json.JSONObject>()
        val customers = mutableMapOf<String, org.json.JSONObject>()
        val receipts = mutableListOf<org.json.JSONObject>()
        val cashClosings = mutableListOf<org.json.JSONObject>()
        val cashEntries = mutableListOf<org.json.JSONObject>()
        var cashOpenedAt = LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toOffsetDateTime().toString()
        val brMoney = java.text.NumberFormat.getCurrencyInstance(java.util.Locale("pt", "BR"))
        val isReceiptInOpenPeriod: (org.json.JSONObject) -> Boolean = { receipt ->
            runCatching {
                java.time.OffsetDateTime.parse(receipt.optString("paid_at"))
                    .isAfter(java.time.OffsetDateTime.parse(cashOpenedAt))
            }.getOrDefault(false)
        }
        fun draw(filter: String = "") {
            list.removeAllViews()
            val q = filter.trim().lowercase()
            when (module) {
                "Rota", "Consulta online", "Agendamentos" -> {
                    val selected = visits.filter { visit ->
                        val customer = customers[visit.optString("customer_id")] ?: org.json.JSONObject()
                        val text = listOf(customer.optString("full_name"), customer.optString("neighborhood"), customer.optString("city"),
                            customer.optString("address_line"), customer.optString("address_number"), visit.optString("visit_status"), visit.optString("scheduled_at"))
                            .joinToString(" ").lowercase()
                        text.contains(q)
                    }
                    if (selected.isEmpty()) {
                        addCard("Nenhum registro encontrado", "Sua empresa ainda não atribuiu visitas a esta rota ou a busca não encontrou resultados.")
                    }
                    selected.forEach { visit ->
                        val c = customers[visit.optString("customer_id")] ?: org.json.JSONObject()
                        val name = c.optString("full_name").ifBlank { "Cliente sem identificação" }
                        val address = listOf(c.optString("address_line"), c.optString("address_number"), c.optString("neighborhood"), c.optString("city"))
                            .filter { it.isNotBlank() }.joinToString(" · ")
                        val state = when (visit.optString("visit_status")) {
                            "visited" -> "VISITADO"; "no_answer" -> "NÃO ATENDEU"; "rescheduled" -> "REAGENDADO"; "refused" -> "RECUSOU"; else -> "PENDENTE"
                        }
                        val date = visit.optString("scheduled_at").take(16).replace("T", " ")
                        val details = listOf(address, "Situação: $state", date.takeIf { it.isNotBlank() }?.let { "Agendado: $it" } ?: "").filter { it.isNotBlank() }.joinToString("\n")
                        val card = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12))
                            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(12).toFloat(); setStroke(dp(1), LINE) }
                        }
                        list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
                        addText(card, name, 15f, INK, true, 0, 0, 0, 4)
                        addText(card, details, 12f, MUTED, false, 0, 0, 0, 8)
                        if (module != "Consulta online") {
                            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
                            card.addView(actions)
                            fun persistVisit(value: String, note: String? = null, newDateTime: String? = null) {
                                val current = session
                                if (current == null) {
                                    status.text = "Sessão expirada. Entre novamente."
                                    return
                                }
                                actions.isEnabled = false
                                status.text = "Salvando resultado da visita..."
                                executor.execute {
                                    try {
                                        SupabaseApi.updateCollectorVisit(current, visit.optString("id"), value, note, newDateTime)
                                        runOnUiThread {
                                            visit.put("visit_status", value)
                                            if (!note.isNullOrBlank()) visit.put("notes", note)
                                            if (!newDateTime.isNullOrBlank()) visit.put("scheduled_at", newDateTime)
                                            status.text = "Resultado da visita salvo no APIPAX."
                                            draw(search?.text?.toString().orEmpty())
                                        }
                                    } catch (e: Exception) {
                                        runOnUiThread {
                                            status.text = e.message ?: "Não foi possível atualizar a visita."
                                            actions.isEnabled = true
                                        }
                                    }
                                }
                            }
                            fun askVisitNote(value: String, newDateTime: String? = null) {
                                val noteField = EditText(this@MainActivity).apply {
                                    hint = "Observação do atendimento (opcional)"
                                    minLines = 2
                                    maxLines = 4
                                    setPadding(dp(14), dp(10), dp(14), dp(10))
                                }
                                android.app.AlertDialog.Builder(this@MainActivity)
                                    .setTitle(when (value) {
                                        "visited" -> "Confirmar visita realizada"
                                        "no_answer" -> "Registrar que não atendeu"
                                        "refused" -> "Registrar recusa"
                                        else -> "Confirmar reagendamento"
                                    })
                                    .setView(noteField)
                                    .setNegativeButton("Cancelar", null)
                                    .setPositiveButton("Salvar") { _, _ -> persistVisit(value, noteField.text.toString(), newDateTime) }
                                    .show()
                            }
                            fun askReschedule() {
                                val cal = java.util.Calendar.getInstance()
                                android.app.DatePickerDialog(this@MainActivity, { _, year, month, day ->
                                    cal.set(year, month, day)
                                    android.app.TimePickerDialog(this@MainActivity, { _, hour, minute ->
                                        cal.set(java.util.Calendar.HOUR_OF_DAY, hour)
                                        cal.set(java.util.Calendar.MINUTE, minute)
                                        cal.set(java.util.Calendar.SECOND, 0)
                                        cal.set(java.util.Calendar.MILLISECOND, 0)
                                        val localDateTime = java.time.LocalDateTime.of(
                                            year, month + 1, day, hour, minute
                                        ).atZone(java.time.ZoneId.systemDefault()).toOffsetDateTime().toString()
                                        askVisitNote("rescheduled", localDateTime)
                                    }, 9, 0, true).show()
                                }, cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH), cal.get(java.util.Calendar.DAY_OF_MONTH)).apply {
                                    datePicker.minDate = System.currentTimeMillis()
                                }.show()
                            }
                            fun actionButton(label: String, value: String) {
                                val b = Button(this@MainActivity).apply {
                                    text = label
                                    isAllCaps = false
                                    textSize = 9f
                                    setTextColor(Color.WHITE)
                                    backgroundTintList = android.content.res.ColorStateList.valueOf(
                                        when (value) { "visited" -> TEAL; "refused" -> RED; else -> BLUE }
                                    )
                                }
                                actions.addView(b, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                                    leftMargin = dp(2); rightMargin = dp(2)
                                })
                                b.setOnClickListener {
                                    when (value) {
                                        "rescheduled" -> askReschedule()
                                        else -> askVisitNote(value)
                                    }
                                }
                            }
                            if (visit.optString("visit_status") != "visited") {
                                actionButton("VISITADO", "visited")
                                actionButton("NÃO ATENDEU", "no_answer")
                                actionButton("REAGENDAR", "rescheduled")
                                actionButton("RECUSOU", "refused")
                            } else addText(card, "Visita concluída", 11f, TEAL, true, 0, 0, 0, 0)
                        }
                    }
                }
                "Recibos diversos", "Meu caixa" -> {
                    val periodReceipts = receipts.filter { isReceiptInOpenPeriod(it) }
                    if (module == "Meu caixa") {
                        val cash = periodReceipts.filter { it.optString("payment_method").lowercase() in listOf("cash", "dinheiro") }.sumOf { it.optDouble("total_amount") }
                        val pix = periodReceipts.filter { it.optString("payment_method").lowercase() == "pix" }.sumOf { it.optDouble("total_amount") }
                        val debit = periodReceipts.filter { it.optString("payment_method").lowercase() in listOf("debit", "debito", "débito") }.sumOf { it.optDouble("total_amount") }
                        val credit = periodReceipts.filter { it.optString("payment_method").lowercase() in listOf("credit", "credito", "crédito") }.sumOf { it.optDouble("total_amount") }
                        val other = periodReceipts.filter { it.optString("payment_method").lowercase() !in listOf("cash", "dinheiro", "pix", "debit", "debito", "débito", "credit", "credito", "crédito") }.sumOf { it.optDouble("total_amount") }
                        val total = periodReceipts.sumOf { it.optDouble("total_amount") }
                        addCard("CAIXA EM ABERTO", "Início: ${cashOpenedAt.take(16).replace("T", " ")}\n${periodReceipts.size} recebimento(s) nesta jornada", TEAL)
                        addCard("TOTAL RECEBIDO", brMoney.format(total), NAVY)
                        addCard("DINHEIRO", brMoney.format(cash), TEAL)
                        addCard("PIX", brMoney.format(pix), TEAL)
                        addCard("CARTÃO DE DÉBITO", brMoney.format(debit), TEAL)
                        addCard("CARTÃO DE CRÉDITO", brMoney.format(credit), TEAL)
                        addCard("OUTROS", brMoney.format(other), MUTED)
                        addCard("CONFERÊNCIA", "O total considera somente recibos registrados para sua conta após o último fechamento.")
                        val expenses = cashEntries.filter { it.optString("entry_type") == "expense" }
                        val expenseTotal = expenses.sumOf { it.optDouble("amount") }
                        addCard("DESPESAS DA JORNADA", "${expenses.size} lançamento(s) · ${brMoney.format(expenseTotal)}", if (expenseTotal > 0) RED else MUTED)
                        expenses.forEach { entry -> addCard(entry.optString("description"), "${brMoney.format(entry.optDouble("amount"))} · ${entry.optString("created_at").take(16).replace("T", " ")}", RED) }
                        if (cashClosings.isNotEmpty()) {
                            val last = cashClosings.first()
                            val declaredText = if (last.isNull("declared_cash_amount")) "Não informado" else brMoney.format(last.optDouble("declared_cash_amount"))
                            addCard("ÚLTIMO FECHAMENTO", "Data: ${last.optString("closed_at").take(16).replace("T", " ")}\nTotal: ${brMoney.format(last.optDouble("total_amount"))}\nDinheiro declarado: $declaredText")
                        }
                    }
                    val selected = periodReceipts.filter { r ->
                        listOf(r.optString("receipt_number"), r.optString("customer_name"), r.optString("payment_method"), r.optString("paid_at"))
                            .joinToString(" ").lowercase().contains(q)
                    }
                    if (selected.isEmpty()) addCard("Nenhum recebimento encontrado", if (module == "Meu caixa") "Os recebimentos desta jornada aparecerão aqui após a sincronização." else "Os comprovantes registrados por este usuário aparecerão aqui após a sincronização.")
                    selected.forEach { r ->
                        val amount = brMoney.format(r.optDouble("total_amount"))
                        val detail = "Recibo nº ${r.optString("receipt_number")} · $amount\n${r.optString("payment_method")} · ${r.optString("paid_at").take(16).replace("T"," ")}"
                        addCard(r.optString("customer_name", "Cliente"), detail, TEAL) { printStoredReceipt(r) }
                    }
                }
                "Vendas" -> addCard("Acesso de vendedor", "O envio de propostas é permitido somente a contas com perfil Vendedor.")
                else -> addCard("Área não disponível", "Este módulo não está habilitado para o perfil atual.")
            }
        }
        var load: () -> Unit = {}
        refresh.setOnClickListener { load() }
        search?.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { draw(s?.toString().orEmpty()) }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        load = {
            val current = session
            if (current == null) status.text = "Sessão expirada. Entre novamente."
            else {
                refresh.isEnabled = false
                status.text = "Sincronizando informações..."
                executor.execute {
                    try {
                        if (module == "Recibos diversos" || module == "Meu caixa") {
                            val rows = SupabaseApi.getCollectorReceipts(current)
                            val closures = if (module == "Meu caixa") SupabaseApi.getCollectorCashClosings(current) else org.json.JSONArray()
                            val entries = if (module == "Meu caixa") SupabaseApi.getCollectorCashEntries(current) else org.json.JSONArray()
                            runOnUiThread {
                                receipts.clear()
                                for (i in 0 until rows.length()) receipts.add(rows.getJSONObject(i))
                                cashClosings.clear()
                                for (i in 0 until closures.length()) cashClosings.add(closures.getJSONObject(i))
                                cashEntries.clear()
                                for (i in 0 until entries.length()) cashEntries.add(entries.getJSONObject(i))
                                if (module == "Meu caixa") {
                                    cashOpenedAt = cashClosings.firstOrNull()?.optString("closed_at")?.takeIf { it.isNotBlank() }
                                        ?: LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toOffsetDateTime().toString()
                                    val currentRows = receipts.filter { isReceiptInOpenPeriod(it) }
                                    status.text = "${currentRows.size} recebimento(s) desde a abertura atual · ${brMoney.format(currentRows.sumOf { it.optDouble("total_amount") })}"
                                } else status.text = "${receipts.size} comprovante(s) disponível(is). Toque para abrir a impressão."
                                draw(search?.text?.toString().orEmpty())
                                refresh.isEnabled = true
                            }
                        } else {
                            val data = SupabaseApi.getCollectorPortfolio(current)
                            runOnUiThread {
                                visits.clear(); customers.clear()
                                val vr = data.optJSONArray("visits") ?: org.json.JSONArray()
                                for (i in 0 until vr.length()) visits.add(vr.getJSONObject(i))
                                val cr = data.optJSONArray("customers") ?: org.json.JSONArray()
                                for (i in 0 until cr.length()) { val c = cr.getJSONObject(i); customers[c.optString("id")] = c }
                                status.text = "${visits.size} visita(s) vinculada(s) ao seu usuário."
                                draw(search?.text?.toString().orEmpty())
                                refresh.isEnabled = true
                            }
                        }
                    } catch (e: Exception) {
                        runOnUiThread { status.text = e.message ?: "Falha ao consultar o módulo."; refresh.isEnabled = true }
                    }
                }
            }
        }
        expenseButton?.setOnClickListener {
            val current = session
            if (current == null || current.role != "collector") { status.text = "Somente o cobrador autenticado pode registrar despesas."; return@setOnClickListener }
            val description = EditText(this).apply { hint = "Descrição da despesa"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
            val amount = EditText(this).apply { hint = "Valor (R$)"; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL }
            val notes = EditText(this).apply { hint = "Observações (opcional)"; minLines = 2; maxLines = 3 }
            val fields = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0); addView(description, LinearLayout.LayoutParams(-1, dp(52))); addView(amount, LinearLayout.LayoutParams(-1, dp(52))); addView(notes, LinearLayout.LayoutParams(-1, dp(82))) }
            val dialog = android.app.AlertDialog.Builder(this).setTitle("Registrar despesa").setView(fields).setNegativeButton("Cancelar", null).setPositiveButton("Salvar despesa", null).create()
            dialog.setOnShowListener {
                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val raw = amount.text.toString().trim().replace(".", "").replace(",", ".")
                    val value = raw.toDoubleOrNull()
                    if (description.text.toString().trim().length < 2 || value == null || value <= 0) { status.text = "Informe a descrição e um valor válido maior que zero."; return@setOnClickListener }
                    expenseButton.isEnabled = false
                    status.text = "Registrando despesa..."
                    executor.execute {
                        try {
                            val saved = SupabaseApi.createCollectorExpense(current, description.text.toString(), value, notes.text.toString())
                            runOnUiThread { cashEntries.add(0, saved); status.text = "Despesa registrada com sucesso."; draw(search?.text?.toString().orEmpty()); expenseButton.isEnabled = true; dialog.dismiss() }
                        } catch (e: Exception) { runOnUiThread { status.text = e.message ?: "Não foi possível registrar a despesa."; expenseButton.isEnabled = true } }
                    }
                }
            }
            dialog.show()
        }
        closeCashButton?.setOnClickListener {
            val current = session
            if (current == null) {
                status.text = "Sessão expirada. Entre novamente."
                return@setOnClickListener
            }
            val periodReceipts = receipts.filter { it.optString("paid_at") >= cashOpenedAt }
            val cash = periodReceipts.filter { it.optString("payment_method").lowercase() in listOf("cash", "dinheiro") }.sumOf { it.optDouble("total_amount") }
            val pix = periodReceipts.filter { it.optString("payment_method").lowercase() == "pix" }.sumOf { it.optDouble("total_amount") }
            val debit = periodReceipts.filter { it.optString("payment_method").lowercase() in listOf("debit", "debito", "débito") }.sumOf { it.optDouble("total_amount") }
            val credit = periodReceipts.filter { it.optString("payment_method").lowercase() in listOf("credit", "credito", "crédito") }.sumOf { it.optDouble("total_amount") }
            val other = periodReceipts.filter { it.optString("payment_method").lowercase() !in listOf("cash", "dinheiro", "pix", "debit", "debito", "débito", "credit", "credito", "crédito") }.sumOf { it.optDouble("total_amount") }
            val total = periodReceipts.sumOf { it.optDouble("total_amount") }
            val declared = EditText(this).apply { hint = "Dinheiro contado em mãos (R$)"; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL }
            val notes = EditText(this).apply { hint = "Observações do fechamento (opcional)"; minLines = 2; maxLines = 3 }
            val fields = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(8), dp(20), 0)
                val summary = TextView(this@MainActivity).apply {
                    text = "Total do sistema: ${brMoney.format(total)}\nDinheiro: ${brMoney.format(cash)} · Pix: ${brMoney.format(pix)}\nDébito: ${brMoney.format(debit)} · Crédito: ${brMoney.format(credit)} · Outros: ${brMoney.format(other)}\nRecibos: ${periodReceipts.size}"
                    textSize = 13f; setTextColor(INK); setPadding(0, 0, 0, dp(12))
                }
                addView(summary)
                addView(declared, LinearLayout.LayoutParams(-1, dp(52)))
                addView(notes, LinearLayout.LayoutParams(-1, dp(84)))
            }
            android.app.AlertDialog.Builder(this)
                .setTitle("Conferir e fechar caixa")
                .setView(fields)
                .setNegativeButton("Voltar", null)
                .setPositiveButton("Confirmar fechamento") { _, _ ->
                    val raw = declared.text.toString().trim().replace(".", "").replace(",", ".")
                    val declaredAmount = raw.toDoubleOrNull()
                    if (declared.text.isNotBlank() && (declaredAmount == null || declaredAmount < 0)) {
                        status.text = "Informe um valor válido para o dinheiro contado."
                        return@setPositiveButton
                    }
                    closeCashButton.isEnabled = false
                    status.text = "Gravando fechamento do caixa..."
                    val periodStart = cashOpenedAt
                    val closingNotes = notes.text.toString()
                    executor.execute {
                        try {
                            val closed = SupabaseApi.closeCollectorCash(current, periodStart, periodReceipts.size, total, cash, pix, debit, credit, other, declaredAmount, closingNotes)
                            runOnUiThread {
                                cashClosings.add(0, closed)
                                cashOpenedAt = closed.optString("closed_at").ifBlank { java.time.OffsetDateTime.now().toString() }
                                status.text = "Caixa fechado e conferência registrada no APIPAX."
                                draw(search?.text?.toString().orEmpty())
                                closeCashButton.isEnabled = true
                            }
                        } catch (e: Exception) {
                            runOnUiThread { status.text = e.message ?: "Não foi possível fechar o caixa."; closeCashButton.isEnabled = true }
                        }
                    }
                }.show()
        }
        load()
    }

    private fun printStoredReceipt(data: org.json.JSONObject) {
        val prefs = getSharedPreferences("apipax_printer", MODE_PRIVATE)
        val address = prefs.getString("printer_address", null)
        if (!address.isNullOrBlank()) {
            val width = prefs.getInt("width", 32).coerceIn(32, 48)
            val copies = prefs.getInt("copies", 1).coerceIn(1, 3)
            val company = data.optJSONObject("company_snapshot") ?: org.json.JSONObject()
            val companyName = company.optString("trade_name").ifBlank { company.optString("legal_name", session?.companyName ?: "APIPAX") }
            val amount = java.text.NumberFormat.getCurrencyInstance(java.util.Locale("pt", "BR")).format(data.optDouble("total_amount"))
            val charset = if (prefs.getBoolean("accents", true)) Charsets.UTF_8 else java.nio.charset.Charset.forName("CP437")
            val lines = listOfNotNull(
                if (prefs.getBoolean("logo", true)) "APIPAX".centerThermal(width) else null,
                "SEGUNDA VIA DE RECIBO".centerThermal(width),
                "-".repeat(width),
                "Empresa: $companyName".take(width),
                "Cliente: ${data.optString("customer_name")}".take(width),
                "Recibo: ${data.optString("receipt_number")}".take(width),
                "Valor: $amount".take(width),
                "Pagamento: ${data.optString("payment_method")}".take(width),
                "Data: ${data.optString("paid_at")}".take(width),
                "-".repeat(width),
                "Segunda via de comprovante".take(width),
                "ja registrado no APIPAX.".take(width),
                "", "", ""
            ).joinToString("\n")
            executor.execute {
                try {
                    val adapter = getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter ?: throw IllegalStateException("Bluetooth indisponível.")
                    if (!adapter.isEnabled) throw IllegalStateException("Ative o Bluetooth do aparelho.")
                    val device = adapter.getRemoteDevice(address)
                    val socket = device.createRfcommSocketToServiceRecord(java.util.UUID.fromString("00001101-0000-1000-8000-00805F9B34FB"))
                    adapter.cancelDiscovery()
                    socket.connect()
                    val out = socket.outputStream
                    out.write(byteArrayOf(0x1B, 0x40))
                    repeat(copies) {
                        out.write(lines.toByteArray(charset))
                        out.write(byteArrayOf(0x1D, 0x56, 0x00))
                    }
                    out.flush()
                    socket.close()
                    runOnUiThread { android.widget.Toast.makeText(this, "Segunda via enviada à impressora.", android.widget.Toast.LENGTH_LONG).show() }
                } catch (e: Exception) {
                    runOnUiThread {
                        android.widget.Toast.makeText(this, "Impressora indisponível. Abrindo impressão do Android.", android.widget.Toast.LENGTH_LONG).show()
                        printStoredReceiptSystem(data)
                    }
                }
            }
            return
        }
        printStoredReceiptSystem(data)
    }

    private fun printStoredReceiptSystem(data: org.json.JSONObject) {
        val esc: (String) -> String = { Html.escapeHtml(it) }
        val company = data.optJSONObject("company_snapshot") ?: org.json.JSONObject()
        val companyName = company.optString("trade_name").ifBlank { company.optString("legal_name", session?.companyName ?: "APIPAX") }
        val amount = java.text.NumberFormat.getCurrencyInstance(java.util.Locale("pt", "BR")).format(data.optDouble("total_amount"))
        val html = "<html><body style='font-family:Arial;color:#122b3d;padding:24px'>" +
            "<h2 style='text-align:center;color:#0d334b'>APIPAX</h2><h3 style='text-align:center'>SEGUNDA VIA DE RECIBO</h3>" +
            "<p><b>Empresa:</b> ${esc(companyName)}</p><p><b>Cliente:</b> ${esc(data.optString("customer_name"))}</p>" +
            "<p><b>Recibo:</b> ${esc(data.optString("receipt_number"))}</p><p><b>Valor:</b> $amount</p>" +
            "<p><b>Pagamento:</b> ${esc(data.optString("payment_method"))}</p><p><b>Data:</b> ${esc(data.optString("paid_at"))}</p>" +
            "<p>Segunda via de comprovante já registrado no APIPAX.</p></body></html>"
        val web = WebView(this)
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                val manager = getSystemService(PRINT_SERVICE) as PrintManager
                manager.print("APIPAX-Recibo-${data.optString("receipt_number")}", view.createPrintDocumentAdapter("APIPAX-Recibo"), android.print.PrintAttributes.Builder().build())
                frame.removeView(view)
            }
        }
        frame.addView(web, FrameLayout.LayoutParams(1, 1))
        web.loadDataWithBaseURL(null, html, "text/HTML", "UTF-8", null)
    }

    private fun showCollections(city: String? = null, neighborhood: String? = null, street: String? = null) {
        currentScreen = Screen.COLLECTIONS
        setupFrame()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        frame.addView(root, FrameLayout.LayoutParams(-1, -1))
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(8)); setBackgroundColor(NAVY) }
        root.addView(header, LinearLayout.LayoutParams(-1, dp(62)))
        val back = Button(this).apply { text = "‹"; textSize = 28f; isAllCaps = false; setTextColor(Color.WHITE); backgroundTintList = android.content.res.ColorStateList.valueOf(BLUE) }
        header.addView(back, LinearLayout.LayoutParams(dp(48), dp(44)))
        val headerTitle = TextView(this).apply { text = "Cobranças"; textSize = 20f; setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif", Typeface.BOLD); setPadding(dp(12), 0, 0, 0) }
        header.addView(headerTitle, LinearLayout.LayoutParams(0, -2, 1f))
        back.setOnClickListener {
            when { street != null -> showCollections(city, neighborhood); neighborhood != null -> showCollections(city); city != null -> showCollections(); else -> showHome() }
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(24)) }
        scroll.addView(body)
        val heading = when { street != null -> "CLIENTES DA RUA"; neighborhood != null -> "RUAS DO BAIRRO"; city != null -> "BAIRROS DA CIDADE"; else -> "SELECIONE A CIDADE" }
        val subtitle = when { street != null -> "$street · $neighborhood · $city"; neighborhood != null -> "$neighborhood · $city"; city != null -> "Selecione o bairro onde fará a cobrança."; else -> "Selecione uma cidade cadastrada para iniciar." }
        addText(body, heading, 11f, TEAL, true, 0, 0, 0, 5)
        addText(body, subtitle, 13f, MUTED, false, 0, 0, 0, 12)
        val status = addText(body, "Carregando cidades e rota...", 12f, MUTED, false, 0, 4, 0, 10)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(list, LinearLayout.LayoutParams(-1, -2))
        val customers = mutableListOf<org.json.JSONObject>()
        val contractsByCustomer = mutableMapOf<String, org.json.JSONObject>()
        val installmentsByContract = mutableMapOf<String, MutableList<org.json.JSONObject>>()
        fun streetName(c: org.json.JSONObject) = c.optString("street").ifBlank { c.optString("address_line") }.ifBlank { "Rua não informada" }.trim()
        fun addChoice(name: String, detail: String, count: Int, action: () -> Unit) {
            val card = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(15), dp(15), dp(14), dp(15)); background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(13).toFloat(); setStroke(dp(1), LINE) }; elevation = dp(1).toFloat(); isClickable = true; isFocusable = true }
            list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
            val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            card.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            addText(labels, name, 16f, INK, true, 0, 0, 0, 4)
            addText(labels, detail, 12f, MUTED, false, 0, 0, 0, 0)
            val qty = TextView(this).apply { text = count.toString(); textSize = 14f; setTextColor(TEAL); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; background = GradientDrawable().apply { setColor(BG); cornerRadius = dp(18).toFloat() }; setPadding(dp(11), dp(7), dp(11), dp(7)) }
            card.addView(qty)
            card.addView(TextView(this).apply { text = "›"; textSize = 26f; setTextColor(TEAL); setPadding(dp(10), 0, 0, 0) })
            card.setOnClickListener { action() }
        }
        fun render() {
            list.removeAllViews()
            val cityRows = customers.filter { it.optString("city").trim().equals(city, true) }
            val neighborhoodRows = cityRows.filter { it.optString("neighborhood").trim().equals(neighborhood, true) }
            when {
                street != null -> {
                    val rows = neighborhoodRows.filter { streetName(it).equals(street, true) }.sortedBy { it.optString("full_name") }
                    if (rows.isEmpty()) addText(list, "Nenhum cliente encontrado nesta rua.", 13f, MUTED, false, 0, 8, 0, 8)
                    rows.forEach { customer ->
                        val contract = contractsByCustomer[customer.optString("id")]
                        val installments = contract?.let { installmentsByContract[it.optString("id")] } ?: emptyList()
                        val overdue = installments.count { runCatching { LocalDate.parse(it.optString("due_date")).isBefore(LocalDate.now()) }.getOrDefault(false) }
                        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(13), dp(14), dp(13)); background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(13).toFloat(); setStroke(dp(1), LINE) }; elevation = dp(1).toFloat(); isClickable = true; isFocusable = true }
                        list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
                        addText(card, customer.optString("full_name", "Cliente"), 16f, INK, true, 0, 0, 0, 4)
                        addText(card, "Nº ${customer.optString("address_number")} · ${customer.optString("neighborhood")} · ${customer.optString("city")}", 12f, MUTED, false, 0, 0, 0, 8)
                        val amount = installments.sumOf { it.optDouble("amount", 0.0) }
                        addText(card, "${installments.size} mensalidade(s) pendente(s) · ${overdue} em atraso", 12f, if (overdue > 0) RED else TEAL, true, 0, 0, 0, 3)
                        addText(card, "Total pendente: " + java.text.NumberFormat.getCurrencyInstance(java.util.Locale("pt", "BR")).format(amount), 13f, INK, true, 0, 0, 0, 0)
                        card.setOnClickListener { showCollectionDetail(customer, contract, installments, city, neighborhood, street) }
                    }
                }
                neighborhood != null -> {
                    val streets = neighborhoodRows.map { streetName(it) }.distinct().sorted()
                    if (streets.isEmpty()) addText(list, "Nenhuma rua cadastrada neste bairro.", 13f, MUTED, false, 0, 8, 0, 8)
                    streets.forEach { name -> addChoice(name, "Ruas cadastradas neste bairro", neighborhoodRows.count { streetName(it).equals(name, true) }) { showCollections(city, neighborhood, name) } }
                }
                city != null -> {
                    val neighborhoods = cityRows.map { it.optString("neighborhood").trim() }.filter { it.isNotBlank() }.distinct().sorted()
                    if (neighborhoods.isEmpty()) addText(list, "Nenhum bairro cadastrado nesta cidade.", 13f, MUTED, false, 0, 8, 0, 8)
                    neighborhoods.forEach { name -> addChoice(name, "Bairros cadastrados", cityRows.count { it.optString("neighborhood").trim().equals(name, true) }) { showCollections(city, name) } }
                }
                else -> {
                    val cities = customers.map { it.optString("city").trim() }.filter { it.isNotBlank() }.distinct().sorted()
                    if (cities.isEmpty()) addText(list, "Nenhuma cidade cadastrada na sua rota.", 13f, MUTED, false, 0, 8, 0, 8)
                    cities.forEach { name -> addChoice(name, "Cidades cadastradas", customers.count { it.optString("city").trim().equals(name, true) }) { showCollections(name) } }
                }
            }
        }
        val refresh = secondaryButton("Atualizar cidades e rota")
        fun loadPortfolio() {
            val current = session
            if (current == null) { status.text = "Sessão expirada. Entre novamente."; return }
            refresh.isEnabled = false
            status.text = "Sincronizando cidades, bairros, ruas e clientes..."
            executor.execute {
                try {
                    val data = SupabaseApi.getCollectorPortfolio(current)
                    runOnUiThread {
                        customers.clear(); contractsByCustomer.clear(); installmentsByContract.clear()
                        val customerRows = data.getJSONArray("customers")
                        for (i in 0 until customerRows.length()) customers.add(customerRows.getJSONObject(i))
                        val contractRows = data.getJSONArray("contracts")
                        for (i in 0 until contractRows.length()) {
                            val contract = contractRows.getJSONObject(i)
                            val customerId = contract.optString("customer_id")
                            if (!contractsByCustomer.containsKey(customerId)) contractsByCustomer[customerId] = contract
                        }
                        val installmentRows = data.getJSONArray("installments")
                        for (i in 0 until installmentRows.length()) {
                            val installment = installmentRows.getJSONObject(i)
                            installmentsByContract.getOrPut(installment.optString("contract_id")) { mutableListOf() }.add(installment)
                        }
                        status.text = "${customers.size} cliente(s) carregados na sua rota."
                        refresh.isEnabled = true
                        render()
                    }
                } catch (e: Exception) { runOnUiThread { status.text = e.message ?: "Não foi possível carregar sua rota."; refresh.isEnabled = true } }
            }
        }
        refresh.setOnClickListener { loadPortfolio() }
        loadPortfolio()
    }

    private fun showCollectionDetail(customer: org.json.JSONObject, contract: org.json.JSONObject?, installments: List<org.json.JSONObject>, city: String? = null, neighborhood: String? = null, street: String? = null) {
        currentScreen = Screen.COLLECTIONS
        setupFrame()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        frame.addView(root, FrameLayout.LayoutParams(-1, -1))
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(8)); setBackgroundColor(NAVY) }
        root.addView(header, LinearLayout.LayoutParams(-1, dp(62)))
        val back = Button(this).apply { text = "‹"; textSize = 28f; isAllCaps = false; setTextColor(Color.WHITE); backgroundTintList = android.content.res.ColorStateList.valueOf(BLUE) }
        header.addView(back, LinearLayout.LayoutParams(dp(48), dp(44)))
        val headerTitle = TextView(this).apply {
            text = "Detalhes da cobrança"
            textSize = 18f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setPadding(dp(10), 0, 0, 0)
        }
        header.addView(headerTitle, LinearLayout.LayoutParams(0, -2, 1f))
        back.setOnClickListener { showCollections(city, neighborhood, street) }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(18), dp(18), dp(24)) }
        scroll.addView(body)
        addText(body, customer.optString("full_name"), 21f, INK, true, 0, 0, 0, 5)
        val customerAddress = listOf(customer.optString("address_line"), customer.optString("address_number"), customer.optString("neighborhood"), customer.optString("city"), customer.optString("state"))
            .filter { it.isNotBlank() }.joinToString(", ")
        addText(body, listOf(customer.optString("phone"), customerAddress).filter { it.isNotBlank() }.joinToString(" · "), 12f, MUTED, false, 0, 0, 0, 10)

        // Ações rápidas do associado inspiradas no modelo de referência.
        // Usam os dados reais do cadastro e não solicitam permissões de contatos/localização.
        val quickActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        body.addView(quickActions, LinearLayout.LayoutParams(-1, dp(48)).apply { bottomMargin = dp(12) })
        fun quickAction(label: String, action: () -> Unit) {
            val button = secondaryButton(label)
            quickActions.addView(button, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                leftMargin = dp(3); rightMargin = dp(3)
            })
            button.setOnClickListener { action() }
        }
        val phoneDigits = customer.optString("phone").filter { it.isDigit() }
        quickAction("Ligar") {
            if (phoneDigits.isBlank()) android.widget.Toast.makeText(this, "Telefone não cadastrado.", android.widget.Toast.LENGTH_SHORT).show()
            else runCatching {
                startActivity(Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:$phoneDigits")))
            }.onFailure {
                android.widget.Toast.makeText(this, "Não foi possível abrir o discador.", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        quickAction("WhatsApp") {
            if (phoneDigits.length < 10) android.widget.Toast.makeText(this, "Telefone/WhatsApp não cadastrado corretamente.", android.widget.Toast.LENGTH_SHORT).show()
            else {
                val whatsappNumber = if (phoneDigits.startsWith("55")) phoneDigits else "55$phoneDigits"
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://wa.me/$whatsappNumber")))
                }.onFailure {
                    android.widget.Toast.makeText(this, "Não foi possível abrir o WhatsApp.", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
        quickAction("Localização") {
            if (customerAddress.isBlank()) android.widget.Toast.makeText(this, "Endereço não cadastrado.", android.widget.Toast.LENGTH_SHORT).show()
            else runCatching {
                val query = android.net.Uri.encode(customerAddress)
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:0,0?q=$query")))
            }.onFailure {
                android.widget.Toast.makeText(this, "Não foi possível abrir o mapa.", android.widget.Toast.LENGTH_SHORT).show()
            }
        }

        addText(body, "CONTRATO E MENSALIDADES", 11f, TEAL, true, 0, 8, 0, 8)
        if (contract == null) addText(body, "Nenhum contrato localizado para este cliente.", 13f, MUTED, false, 0, 0, 0, 8)
        else {
            addText(body, "Plano: ${contract.optString("plan_code")} · Situação: ${contract.optString("status")}", 13f, INK, true, 0, 0, 0, 4)
            if (installments.isEmpty()) addText(body, "Não há mensalidades pendentes neste contrato.", 13f, TEAL, false, 0, 0, 0, 8)

            // Solicitações financeiras e de cancelamento são enviadas ao escritório.
            // O cobrador nunca altera diretamente o status do contrato.
            addText(body, "SOLICITAÇÕES AO ESCRITÓRIO", 11f, TEAL, true, 0, 12, 0, 6)
            val requestStatus = addText(body, "Negociações e cancelamentos dependem de análise do escritório.", 12f, MUTED, false, 0, 0, 0, 8)
            val requestButtons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            body.addView(requestButtons, LinearLayout.LayoutParams(-1, dp(48)).apply { bottomMargin = dp(10) })
            val negotiateButton = secondaryButton("NEGOCIAR")
            val cancelRequestButton = secondaryButton("SOLICITAR CANCELAMENTO")
            requestButtons.addView(negotiateButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply { rightMargin = dp(4) })
            requestButtons.addView(cancelRequestButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply { leftMargin = dp(4) })
            fun loadRequestHistory() {
                val current = session ?: return
                executor.execute {
                    try {
                        val rows = SupabaseApi.getContractRequests(current, contract.optString("id"))
                        runOnUiThread {
                            if (rows.length() == 0) requestStatus.text = "Nenhuma solicitação enviada para este contrato."
                            else {
                                val latest = rows.getJSONObject(0)
                                val kind = if (latest.optString("request_type") == "negotiation") "Negociação" else "Cancelamento"
                                val state = when (latest.optString("status")) { "approved" -> "AUTORIZADA"; "rejected" -> "RECUSADA"; else -> "AGUARDANDO ESCRITÓRIO" }
                                requestStatus.text = "$kind · $state" + latest.optString("review_notes").takeIf { it.isNotBlank() }?.let { "\\nResposta: $it" }.orEmpty()
                            }
                        }
                    } catch (_: Exception) { }
                }
            }
            loadRequestHistory()
            fun submitRequest(type: String, reason: String, details: org.json.JSONObject) {
                val current = session
                if (current == null) { requestStatus.text = "Sessão expirada. Entre novamente."; return }
                negotiateButton.isEnabled = false
                cancelRequestButton.isEnabled = false
                requestStatus.text = "Enviando solicitação ao escritório..."
                executor.execute {
                    try {
                        SupabaseApi.submitContractRequest(current, contract.optString("id"), type, reason, details)
                        runOnUiThread {
                            requestStatus.text = "Solicitação enviada e registrada. Aguarde a análise do escritório."
                            loadRequestHistory()
                            negotiateButton.isEnabled = true
                            cancelRequestButton.isEnabled = true
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            requestStatus.text = e.message ?: "Não foi possível enviar a solicitação."
                            negotiateButton.isEnabled = true
                            cancelRequestButton.isEnabled = true
                        }
                    }
                }
            }
            negotiateButton.setOnClickListener {
                val terms = EditText(this).apply { hint = "Condições propostas (valores, parcelas, prazo)"; minLines = 3; maxLines = 5 }
                val reason = EditText(this).apply { hint = "Motivo da negociação"; minLines = 2; maxLines = 3 }
                val fields = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0); addView(terms); addView(reason) }
                val dialog = android.app.AlertDialog.Builder(this)
                    .setTitle("Solicitar negociação")
                    .setView(fields)
                    .setNegativeButton("Voltar", null)
                    .setPositiveButton("Enviar ao escritório", null)
                    .create()
                dialog.setOnShowListener {
                    dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        if (terms.text.toString().trim().length < 8 || reason.text.toString().trim().length < 8) {
                            requestStatus.text = "Informe os termos e o motivo com pelo menos 8 caracteres."
                            return@setOnClickListener
                        }
                        submitRequest("negotiation", reason.text.toString(), org.json.JSONObject().put("terms", terms.text.toString().trim()).put("installment_ids", org.json.JSONArray()))
                        dialog.dismiss()
                    }
                }
                dialog.show()
            }
            cancelRequestButton.setOnClickListener {
                val reason = EditText(this).apply { hint = "Explique por que está solicitando o cancelamento"; minLines = 3; maxLines = 5 }
                android.app.AlertDialog.Builder(this)
                    .setTitle("Solicitar cancelamento")
                    .setView(reason)
                    .setNegativeButton("Voltar", null)
                    .setPositiveButton("Enviar solicitação") { _, _ ->
                        if (reason.text.toString().trim().length < 8) requestStatus.text = "Informe um motivo com pelo menos 8 caracteres."
                        else submitRequest("cancellation", reason.text.toString(), org.json.JSONObject())
                    }.show()
            }

            val selected = mutableMapOf<String, android.widget.CheckBox>()
            installments.forEach { inst ->
                val due = inst.optString("due_date")
                val late = runCatching { LocalDate.parse(due).isBefore(LocalDate.now()) }.getOrDefault(false)
                val amountText = java.text.NumberFormat.getCurrencyInstance(java.util.Locale("pt", "BR")).format(inst.optDouble("amount"))
                val check = android.widget.CheckBox(this).apply {
                    text = "Mensalidade ${inst.optInt("installment_number")}  ·  ${amountText}\\nVencimento: ${due} · ${if (late) "EM ATRASO" else "PENDENTE"}"
                    textSize = 13f
                    setTextColor(if (late) RED else INK)
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    buttonTintList = android.content.res.ColorStateList.valueOf(TEAL)
                }
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(8), dp(5), dp(8), dp(5))
                    background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(11).toFloat(); setStroke(dp(1), LINE) }
                }
                body.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
                row.addView(check)
                selected[inst.optString("id")] = check
            }
            if (installments.isNotEmpty()) {
                addText(body, "FORMA DE RECEBIMENTO", 10f, MUTED, true, 0, 12, 0, 5)
                val methods = listOf("Pix" to "pix", "Carnê" to "carne", "Escritório" to "escritorio", "Cobrador" to "cobrador")
                val method = Spinner(this)
                method.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, methods.map { it.first })
                body.addView(method, LinearLayout.LayoutParams(-1, dp(50)))
                val reference = input("Referência / observação (opcional)", InputType.TYPE_CLASS_TEXT)
                body.addView(reference, fieldParams())
                val payStatus = addText(body, "Selecione as mensalidades recebidas para emitir o recibo.", 12f, MUTED, false, 0, 8, 0, 8)
                val pay = primaryButton("CONFIRMAR RECEBIMENTO E EMITIR RECIBO")
                body.addView(pay, buttonParams(54))
                pay.setOnClickListener {
                    val ids = selected.filterValues { it.isChecked }.keys.toList()
                    if (ids.isEmpty()) { payStatus.text = "Marque ao menos uma mensalidade."; return@setOnClickListener }
                    if (ids.size > 12) { payStatus.text = "Selecione no máximo 12 mensalidades por recibo."; return@setOnClickListener }
                    val current = session
                    if (current == null) { payStatus.text = "Sessão expirada. Entre novamente."; return@setOnClickListener }
                    pay.isEnabled = false
                    payStatus.text = "Registrando pagamento com segurança..."
                    executor.execute {
                        try {
                            val result = SupabaseApi.recordInstallmentsPayment(current, ids, methods[method.selectedItemPosition].second, reference.text.toString().trim())
                            runOnUiThread {
                                payStatus.text = "Pagamento registrado. Recibo nº ${result.optString("receipt_number")}."
                                printCollectionReceipt(result)
                                android.widget.Toast.makeText(this, "Recebimento registrado com sucesso.", android.widget.Toast.LENGTH_LONG).show()
                            }
                        } catch (e: Exception) {
                            runOnUiThread { payStatus.text = e.message ?: "Não foi possível registrar o pagamento."; pay.isEnabled = true }
                        }
                    }
                }
            }
        }
    }

    private fun printCollectionReceipt(data: org.json.JSONObject) {
        val prefs = getSharedPreferences("apipax_printer", MODE_PRIVATE)
        val address = prefs.getString("printer_address", null)
        if (address.isNullOrBlank()) {
            printCollectionReceiptSystem(data)
            return
        }
        val copies = prefs.getInt("copies", 1).coerceIn(1, 3)
        val width = prefs.getInt("width", 32).coerceIn(32, 48)
        val charset = if (prefs.getBoolean("accents", true)) Charsets.UTF_8 else java.nio.charset.Charset.forName("CP437")
        val company = data.optJSONObject("company") ?: org.json.JSONObject()
        val installments = data.optJSONArray("installments") ?: org.json.JSONArray()
        val money = java.text.NumberFormat.getCurrencyInstance(java.util.Locale("pt", "BR"))
        fun fit(value: String): String = value.replace("\r", " ").replace("\n", " ").take(width)
        fun row(label: String, value: String): String {
            val left = fit(label)
            val right = fit(value)
            val room = (width - left.length - right.length).coerceAtLeast(1)
            return left + " ".repeat(room) + right
        }
        val companyName = company.optString("trade_name").ifBlank { company.optString("legal_name", session?.companyName ?: "APIPAX") }
        val method = when (data.optString("payment_method").lowercase()) {
            "cash" -> "Dinheiro"; "pix" -> "Pix"; "debit" -> "Cartao debito"; "credit" -> "Cartao credito"; "other" -> "Outro"
            "carne" -> "Carne"; "escritorio" -> "Escritorio"; "cobrador" -> "Cobrador"; else -> data.optString("payment_method")
        }
        val divider = "-".repeat(width)
        val receipt = buildString {
            if (prefs.getBoolean("logo", true)) append("APIPAX".centerThermal(width)).append("\n")
            append("RECIBO DE PAGAMENTO".centerThermal(width)).append("\n")
            append(divider).append("\n")
            append(fit("Empresa: $companyName")).append("\n")
            append(fit("Cliente: " + data.optString("customer_name"))).append("\n")
            append(fit("Contrato: " + data.optString("contract_number"))).append("\n")
            append(fit("Recibo: " + data.optString("receipt_number"))).append("\n")
            append(fit("Data: " + data.optString("paid_at"))).append("\n")
            append(fit("Forma: $method")).append("\n")
            append(divider).append("\n")
            for (i in 0 until installments.length()) {
                val item = installments.optJSONObject(i) ?: continue
                append(fit("Mensalidade " + item.optInt("number"))).append("\n")
                append(row("Venc. " + item.optString("due_date"), money.format(item.optDouble("amount")))).append("\n")
            }
            append(divider).append("\n")
            append(row("TOTAL RECEBIDO", money.format(data.optDouble("total_amount")))).append("\n")
            append("\nDocumento emitido pelo sistema APIPAX.\n")
            append("Guarde este comprovante.\n")
            append("\n\n")
        }
        executor.execute {
            try {
                val adapter = getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter
                    ?: throw IllegalStateException("Bluetooth indisponivel.")
                if (!adapter.isEnabled) throw IllegalStateException("Ative o Bluetooth do aparelho.")
                val device = adapter.getRemoteDevice(address)
                val socket = device.createRfcommSocketToServiceRecord(java.util.UUID.fromString("00001101-0000-1000-8000-00805F9B34FB"))
                adapter.cancelDiscovery()
                socket.connect()
                val out = socket.outputStream
                out.write(byteArrayOf(0x1B, 0x40))
                repeat(copies) {
                    out.write(receipt.toByteArray(charset))
                    out.write(byteArrayOf(0x1D, 0x56, 0x00))
                }
                out.flush()
                socket.close()
                runOnUiThread {
                    android.widget.Toast.makeText(this, "Recibo enviado à impressora térmica.", android.widget.Toast.LENGTH_LONG).show()
                    showCollections()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    android.widget.Toast.makeText(this, "Impressora indisponível. Abrindo impressão do Android: " + (e.message ?: ""), android.widget.Toast.LENGTH_LONG).show()
                    printCollectionReceiptSystem(data)
                }
            }
        }
    }

    private fun printCollectionReceiptSystem(data: org.json.JSONObject) {
        val company = data.optJSONObject("company") ?: org.json.JSONObject()
        val installments = data.optJSONArray("installments") ?: org.json.JSONArray()
        val esc: (String) -> String = { Html.escapeHtml(it) }
        val money = java.text.NumberFormat.getCurrencyInstance(java.util.Locale("pt", "BR")).format(data.optDouble("total_amount"))
        val companyName = company.optString("trade_name").ifBlank { company.optString("legal_name") }
        val method = when (data.optString("payment_method").lowercase()) {
            "cash" -> "Dinheiro"; "pix" -> "Pix"; "debit" -> "Cartão de débito"; "credit" -> "Cartão de crédito"; "other" -> "Outro"
            "carne" -> "Carnê"; "escritorio" -> "Escritório"; "cobrador" -> "Cobrador"; else -> data.optString("payment_method")
        }
        val lines = (0 until installments.length()).joinToString("") { index ->
            val item = installments.getJSONObject(index)
            "<tr><td>Mensalidade ${item.optInt("number")}</td><td>${esc(item.optString("due_date"))}</td><td style='text-align:right'>${java.text.NumberFormat.getCurrencyInstance(java.util.Locale("pt","BR")).format(item.optDouble("amount"))}</td></tr>"
        }
        fun page(via: String): String =
            "<section style='font:14px Arial;color:#122b3d;padding:22px;max-width:760px;margin:auto;page-break-after:always;border:1px dashed #8aa0aa'>" +
            "<h2 style='text-align:center;color:#0d334b'>APIPAX</h2><h3 style='text-align:center'>RECIBO DE PAGAMENTO</h3>" +
            "<p style='text-align:center;border:1px solid #148b82;padding:8px'><b>VIA ${via}</b></p>" +
            "<p><b>Empresa:</b> ${esc(companyName)}</p>" +
            "<p><b>Cliente:</b> ${esc(data.optString("customer_name"))} &nbsp; <b>Contrato:</b> ${esc(data.optString("contract_number"))}</p>" +
            "<p><b>Recibo:</b> ${esc(data.optString("receipt_number"))} &nbsp; <b>Data:</b> ${esc(data.optString("paid_at"))}</p>" +
            "<p><b>Forma de recebimento:</b> ${esc(method)}</p><table style='width:100%;border-collapse:collapse' border='1' cellpadding='7'><tr><th>Parcela</th><th>Vencimento</th><th>Valor</th></tr>${lines}</table>" +
            "<h2 style='text-align:right'>Total recebido: ${money}</h2><p style='font-size:11px'>Documento emitido pelo sistema APIPAX. Guarde este comprovante.</p>" +
            "<div style='margin-top:50px;border-top:1px solid #122b3d;padding-top:7px;text-align:center'>Assinatura / identificação do recebedor</div></section>"
        val web = WebView(this)
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                val manager = getSystemService(PRINT_SERVICE) as PrintManager
                manager.print("APIPAX-Recibo-${data.optString("receipt_number")}", view.createPrintDocumentAdapter("APIPAX-Recibo"), android.print.PrintAttributes.Builder().build())
                frame.removeView(view)
                showCollections()
            }
        }
        frame.addView(web, FrameLayout.LayoutParams(1, 1))
        web.loadDataWithBaseURL(null, "<html><body>${page("CLIENTE")}${page("ESCRITÓRIO")}</body></html>", "text/HTML", "UTF-8", null)
        }

    private fun String.centerThermal(width: Int): String {
        val value = take(width)
        val left = ((width - value.length) / 2).coerceAtLeast(0)
        return " ".repeat(left) + value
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
        private val RED = Color.rgb(220, 72, 72)
        private val ORANGE = Color.rgb(224, 151, 43)
    }
}
