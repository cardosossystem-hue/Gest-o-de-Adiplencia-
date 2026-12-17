package br.com.cardosossystem.apipaxcollector

import android.location.Location
import android.os.Build
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.util.concurrent.TimeUnit

data class CollectorSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAt: Long,
    val userId: String,
    val organizationId: String,
    val collectorName: String = "Cobrador",
    val companyName: String = "Empresa APIPAX",
    val role: String = "collector"
)

object SupabaseApi {
    private const val BASE_URL = "https://jwlphtedjgdrdtdbclxo.supabase.co"
    private const val PUBLISHABLE_KEY = "sb_publishable_WgZ9LGRovJvNEMdrwwc6JQ_X-eGYHbt"
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    fun signIn(username: String, password: String): CollectorSession {
        val body = JSONObject().put("username", username.trim().lowercase()).put("password", password).toString()
        val request = Request.Builder()
            .url("$BASE_URL/functions/v1/collector-username-login")
            .header("apikey", PUBLISHABLE_KEY)
            .post(body.toRequestBody(jsonType))
            .build()
        val auth = execute(request)
        val user = auth.getJSONObject("user")
        val userId = user.getString("id")
        val access = auth.getString("access_token")
        val refresh = auth.getString("refresh_token")
        val expires = System.currentTimeMillis() / 1000 + auth.optLong("expires_in", 3600)
        val role = auth.optString("role", "collector")
        if (role !in listOf("collector", "seller")) throw IllegalStateException("Este perfil não possui acesso ao aplicativo móvel.")
        val membershipRequest = Request.Builder()
            .url("$BASE_URL/rest/v1/organization_members?select=organization_id,role,active&user_id=eq.$userId&active=eq.true&role=eq.$role&limit=1")
            .header("apikey", PUBLISHABLE_KEY)
            .header("Authorization", "Bearer $access")
            .get().build()
        val membership = executeArray(membershipRequest)
        if (membership.length() == 0) throw IllegalStateException("Este login não está vinculado a um cobrador ativo no APIPAX.")
        val row = membership.getJSONObject(0)
        val organizationId = row.getString("organization_id")
        val collectorName = try {
            val profileRequest = Request.Builder()
                .url("$BASE_URL/rest/v1/user_profiles?select=full_name&user_id=eq.$userId&limit=1")
                .header("apikey", PUBLISHABLE_KEY)
                .header("Authorization", "Bearer $access")
                .get().build()
            executeArray(profileRequest).let { if (it.length() > 0) it.getJSONObject(0).optString("full_name", "Cobrador") else "Cobrador" }
        } catch (_: Exception) { "Cobrador" }
        val companyName = try {
            val companyRequest = Request.Builder()
                .url("$BASE_URL/rest/v1/organizations?select=trade_name,legal_name&id=eq.$organizationId&limit=1")
                .header("apikey", PUBLISHABLE_KEY)
                .header("Authorization", "Bearer $access")
                .get().build()
            executeArray(companyRequest).let { rows -> if (rows.length() > 0) { val company = rows.getJSONObject(0); company.optString("trade_name").ifBlank { company.optString("legal_name", "Empresa APIPAX") } } else "Empresa APIPAX" }
        } catch (_: Exception) { "Empresa APIPAX" }
        return CollectorSession(access, refresh, expires, userId, organizationId, collectorName, companyName, role)
    }

    fun getCollectorPortfolio(session: CollectorSession): JSONObject {
        fun getRows(path: String): JSONArray {
            val request = Request.Builder()
                .url("$BASE_URL/rest/v1/$path")
                .header("apikey", PUBLISHABLE_KEY)
                .header("Authorization", "Bearer ${session.accessToken}")
                .get().build()
            return executeArray(request)
        }
        val visits = getRows("collector_visits?select=id,customer_id,visit_status,route_id,scheduled_at&collector_user_id=eq.${session.userId}&order=scheduled_at.asc")
        val ownContracts = getRows("contracts?select=id,customer_id,plan_code,monthly_amount,status,first_due_date,contract_date&seller_user_id=eq.${session.userId}&order=contract_date.desc")
        val customerIds = ((0 until visits.length()).mapNotNull { visits.optJSONObject(it)?.optString("customer_id")?.takeIf { id -> id.isNotBlank() } } +
            (0 until ownContracts.length()).mapNotNull { ownContracts.optJSONObject(it)?.optString("customer_id")?.takeIf { id -> id.isNotBlank() } }).distinct()
        if (customerIds.isEmpty()) return JSONObject().put("visits", visits).put("customers", JSONArray()).put("contracts", ownContracts).put("installments", JSONArray())
        val customerFilter = URLEncoder.encode("in.(" + customerIds.joinToString(",") + ")", "UTF-8")
        val customers = getRows("customers?select=id,full_name,phone,address_line,address_number,neighborhood,city,contract_number&id=$customerFilter&order=full_name.asc")
        val routeContracts = getRows("contracts?select=id,customer_id,plan_code,monthly_amount,status,first_due_date,contract_date&customer_id=$customerFilter&order=contract_date.desc")
        val mergedContracts = JSONArray()
        val seenContractIds = mutableSetOf<String>()
        for (source in listOf(routeContracts, ownContracts)) for (i in 0 until source.length()) {
            val row = source.getJSONObject(i)
            if (seenContractIds.add(row.optString("id"))) mergedContracts.put(row)
        }
        val contractRows = mergedContracts
        val contractIds = (0 until contractRows.length()).mapNotNull { contractRows.optJSONObject(it)?.optString("id")?.takeIf { id -> id.isNotBlank() } }.distinct()
        val installments = if (contractIds.isEmpty()) JSONArray() else {
            val contractFilter = URLEncoder.encode("in.(" + contractIds.joinToString(",") + ")", "UTF-8")
            getRows("installments?select=id,contract_id,installment_number,due_date,amount,status&contract_id=$contractFilter&status=eq.pending&order=due_date.asc")
        }
        return JSONObject().put("visits", visits).put("customers", customers).put("contracts", contractRows).put("installments", installments)
    }

    fun updateCollectorVisit(
        session: CollectorSession,
        visitId: String,
        status: String,
        notes: String? = null,
        scheduledAt: String? = null
    ) {
        require(status in listOf("visited", "no_answer", "rescheduled", "refused", "pending"))
        if (status == "rescheduled" && scheduledAt.isNullOrBlank()) {
            throw IllegalArgumentException("Informe a nova data e horário da visita.")
        }
        val payload = JSONObject()
            .put("visit_status", status)
            .put("notes", notes?.trim()?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
        if (status == "visited") {
            payload.put("visited_at", java.time.OffsetDateTime.now().toString())
        }
        if (status == "rescheduled") {
            payload.put("scheduled_at", scheduledAt)
        }
        val request = Request.Builder()
            .url("$BASE_URL/rest/v1/collector_visits?id=eq.$visitId&collector_user_id=eq.${session.userId}&organization_id=eq.${session.organizationId}")
            .header("apikey", PUBLISHABLE_KEY)
            .header("Authorization", "Bearer ${session.accessToken}")
            .header("Prefer", "return=representation")
            .patch(payload.toString().toRequestBody(jsonType))
            .build()
        val updated = executeArray(request)
        if (updated.length() == 0) {
            throw IllegalStateException("A visita não foi atualizada. Confira se ela ainda está atribuída à sua conta.")
        }
    }

    fun getCollectorCashEntries(session: CollectorSession): JSONArray {
        val request = Request.Builder()
            .url("$BASE_URL/rest/v1/collector_cash_entries?select=id,entry_type,description,amount,notes,created_at&organization_id=eq.${session.organizationId}&collector_user_id=eq.${session.userId}&order=created_at.desc&limit=1000")
            .header("apikey", PUBLISHABLE_KEY)
            .header("Authorization", "Bearer ${session.accessToken}")
            .get().build()
        return executeArray(request)
    }

    fun createCollectorExpense(session: CollectorSession, description: String, amount: Double, notes: String? = null): JSONObject {
        require(session.role == "collector") { "Somente o cobrador pode lançar despesas." }
        require(description.trim().length in 2..180) { "Informe uma descrição válida." }
        require(amount > 0.0) { "Informe um valor maior que zero." }
        val payload = JSONObject()
            .put("organization_id", session.organizationId)
            .put("collector_user_id", session.userId)
            .put("entry_type", "expense")
            .put("description", description.trim())
            .put("amount", amount)
            .put("notes", notes?.trim()?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
        val request = Request.Builder()
            .url("$BASE_URL/rest/v1/collector_cash_entries")
            .header("apikey", PUBLISHABLE_KEY)
            .header("Authorization", "Bearer ${session.accessToken}")
            .header("Prefer", "return=representation")
            .post(payload.toString().toRequestBody(jsonType))
            .build()
        val rows = executeArray(request)
        if (rows.length() == 0) throw IllegalStateException("A despesa não foi registrada.")
        return rows.getJSONObject(0)
    }

    fun getCollectorReceipts(session: CollectorSession): JSONArray {
        val request = Request.Builder()
            .url("$BASE_URL/rest/v1/payment_receipts?select=*&organization_id=eq.${session.organizationId}&received_by=eq.${session.userId}&order=paid_at.asc&limit=1000")
            .header("apikey", PUBLISHABLE_KEY)
            .header("Authorization", "Bearer ${session.accessToken}")
            .get().build()
        return executeArray(request)
    }

    fun getCollectorCashClosings(session: CollectorSession): JSONArray {
        val request = Request.Builder()
            .url("$BASE_URL/rest/v1/collector_cash_closings?select=*&organization_id=eq.${session.organizationId}&collector_user_id=eq.${session.userId}&order=closed_at.desc&limit=30")
            .header("apikey", PUBLISHABLE_KEY)
            .header("Authorization", "Bearer ${session.accessToken}")
            .get().build()
        return executeArray(request)
    }

    fun closeCollectorCash(
        session: CollectorSession,
        openedAt: String,
        receiptCount: Int,
        totalAmount: Double,
        cashAmount: Double,
        pixAmount: Double,
        debitAmount: Double,
        creditAmount: Double,
        otherAmount: Double,
        declaredCashAmount: Double?,
        notes: String?
    ): JSONObject {
        val payload = JSONObject()
            .put("organization_id", session.organizationId)
            .put("collector_user_id", session.userId)
            .put("opened_at", openedAt)
            .put("closed_at", java.time.OffsetDateTime.now().toString())
            .put("receipt_count", receiptCount)
            .put("total_amount", totalAmount)
            .put("cash_amount", cashAmount)
            .put("pix_amount", pixAmount)
            .put("debit_amount", debitAmount)
            .put("credit_amount", creditAmount)
            .put("other_amount", otherAmount)
            .put("declared_cash_amount", declaredCashAmount ?: JSONObject.NULL)
            .put("notes", notes?.trim()?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
        val request = Request.Builder()
            .url("$BASE_URL/rest/v1/collector_cash_closings")
            .header("apikey", PUBLISHABLE_KEY)
            .header("Authorization", "Bearer ${session.accessToken}")
            .header("Prefer", "return=representation")
            .post(payload.toString().toRequestBody(jsonType))
            .build()
        val rows = executeArray(request)
        if (rows.length() == 0) throw IllegalStateException("O fechamento não foi gravado.")
        return rows.getJSONObject(0)
    }

    fun recordInstallmentsPayment(session: CollectorSession, installmentIds: List<String>, paymentMethod: String, externalReference: String? = null): JSONObject {
        if (installmentIds.isEmpty() || installmentIds.size > 12) throw IllegalArgumentException("Selecione de 1 a 12 mensalidades.")
        val payload = JSONObject()
            .put("p_installment_ids", JSONArray(installmentIds))
            .put("p_payment_method", paymentMethod)
            .put("p_paid_at", java.time.OffsetDateTime.now().toString())
            .put("p_external_reference", externalReference?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
        val request = Request.Builder()
            .url("$BASE_URL/rest/v1/rpc/record_installments_payment")
            .header("apikey", PUBLISHABLE_KEY)
            .header("Authorization", "Bearer ${session.accessToken}")
            .post(payload.toString().toRequestBody(jsonType))
            .build()
        return execute(request)
    }


    fun getContractRequests(session: CollectorSession, contractId: String): org.json.JSONArray {
        val encoded = URLEncoder.encode(contractId, "UTF-8")
        val request = Request.Builder()
            .url("$"+"BASE_URL/rest/v1/collector_contract_requests?select=id,request_type,reason,status,review_notes,created_at,reviewed_at&contract_id=eq.$"+"encoded&order=created_at.desc&limit=20")
            .header("apikey", PUBLISHABLE_KEY)
            .header("Authorization", "Bearer $"+"{session.accessToken}")
            .get().build()
        return executeArray(request)
    }

    fun submitContractRequest(
        session: CollectorSession,
        contractId: String,
        requestType: String,
        reason: String,
        details: JSONObject = JSONObject()
    ): String {
        require(requestType in listOf("negotiation", "cancellation"))
        require(reason.trim().length >= 8) { "Informe um motivo com pelo menos 8 caracteres." }
        val payload = JSONObject()
            .put("p_contract_id", contractId)
            .put("p_request_type", requestType)
            .put("p_reason", reason.trim())
            .put("p_details", details)
        val request = Request.Builder()
            .url("$"+"BASE_URL/rest/v1/rpc/submit_collector_contract_request")
            .header("apikey", PUBLISHABLE_KEY)
            .header("Authorization", "Bearer $"+"{session.accessToken}")
            .post(payload.toString().toRequestBody(jsonType))
            .build()
        val raw = executeScalar(request)
        return runCatching { org.json.JSONTokener(raw).nextValue().toString().trim('"') }.getOrDefault(raw)
    }

    private fun executeScalar(request: Request): String {
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IllegalStateException(apiError(body, response.code))
            return body
        }
    }

    fun createCollectorContract(
        session: CollectorSession,
        customerData: JSONObject,
        planCode: String,
        adhesionFee: Double,
        contractDate: String,
        firstDueDate: String,
        paymentMethod: String,
        dependents: org.json.JSONArray
    ): JSONObject {
        require(session.role == "collector") { "Somente o cobrador pode formalizar contratos por este aplicativo." }
        val payload = JSONObject()
            .put("p_organization_id", session.organizationId)
            .put("p_customer", customerData)
            .put("p_plan_code", planCode)
            .put("p_adhesion_fee", adhesionFee)
            .put("p_contract_date", contractDate)
            .put("p_first_due_date", firstDueDate)
            .put("p_payment_method", paymentMethod.ifBlank { JSONObject.NULL })
            .put("p_dependents", dependents)
        val request = Request.Builder()
            .url("$BASE_URL/rest/v1/rpc/collector_create_contract")
            .header("apikey", PUBLISHABLE_KEY)
            .header("Authorization", "Bearer ${session.accessToken}")
            .post(payload.toString().toRequestBody(jsonType))
            .build()
        return execute(request)
    }

    fun getSellerPlans(session: CollectorSession): List<JSONObject> {
        val request = Request.Builder()
            .url("$BASE_URL/rest/v1/organization_plans?select=plan_code,plan_name,monthly_amount,benefits,max_dependents&organization_id=eq.${session.organizationId}&active=eq.true&order=plan_name")
            .header("apikey", PUBLISHABLE_KEY)
            .header("Authorization", "Bearer ${session.accessToken}")
            .get().build()
        val rows = executeArray(request)
        return (0 until rows.length()).map { rows.getJSONObject(it) }
    }

    fun submitSellerSale(session: CollectorSession, customerData: JSONObject, planCode: String, adhesionFee: Double, firstDueDate: String): String {
        val payload = JSONObject().put("organization_id", session.organizationId)
            .put("seller_user_id", session.userId).put("seller_name", session.collectorName)
            .put("customer_data", customerData).put("plan_code", planCode)
            .put("adhesion_fee", adhesionFee).put("first_due_date", firstDueDate)
        val request = Request.Builder().url("$BASE_URL/rest/v1/sales_submissions")
            .header("apikey", PUBLISHABLE_KEY)
            .header("Authorization", "Bearer ${session.accessToken}")
            .header("Prefer", "return=representation")
            .post(payload.toString().toRequestBody(jsonType)).build()
        val rows = executeArray(request)
        if (rows.length() == 0) throw IllegalStateException("A proposta não foi registrada.")
        return rows.getJSONObject(0).getString("id")
    }

    fun registerDevice(session: CollectorSession, deviceId: String) {
        val payload = JSONObject()
            .put("organization_id", session.organizationId)
            .put("collector_user_id", session.userId)
            .put("device_id", deviceId)
            .put("device_model", "${Build.MANUFACTURER} ${Build.MODEL}".take(120))
            .put("active", true)
        val request = Request.Builder()
            .url("$BASE_URL/rest/v1/collector_devices?on_conflict=organization_id,device_id")
            .header("apikey", PUBLISHABLE_KEY)
            .header("Authorization", "Bearer ${session.accessToken}")
            .header("Prefer", "resolution=ignore-duplicates,return=minimal")
            .post(payload.toString().toRequestBody(jsonType))
            .build()
        executeNoBody(request)
    }

    fun refreshIfNeeded(session: CollectorSession): CollectorSession {
        if (session.expiresAt > System.currentTimeMillis() / 1000 + 120) return session
        val body = JSONObject().put("refresh_token", session.refreshToken).toString()
        val request = Request.Builder()
            .url("$BASE_URL/auth/v1/token?grant_type=refresh_token")
            .header("apikey", PUBLISHABLE_KEY)
            .post(body.toRequestBody(jsonType)).build()
        val auth = execute(request)
        return session.copy(
            accessToken = auth.getString("access_token"),
            refreshToken = auth.optString("refresh_token", session.refreshToken),
            expiresAt = System.currentTimeMillis() / 1000 + auth.optLong("expires_in", 3600)
        )
    }

    fun insertLocation(
        session: CollectorSession,
        location: Location,
        deviceId: String,
        batteryPercent: Int,
        eventId: String,
        isMocked: Boolean,
        source: String = "background"
    ) {
        val payload = JSONObject()
            .put("id", eventId)
            .put("organization_id", session.organizationId)
            .put("collector_user_id", session.userId)
            .put("latitude", location.latitude)
            .put("longitude", location.longitude)
            .put("accuracy_m", if (location.hasAccuracy()) location.accuracy.toDouble() else JSONObject.NULL)
            .put("recorded_at", Instant.ofEpochMilli(location.time).toString())
            .put("source", source)
            .put("device_id", deviceId)
            .put("device_model", "${Build.MANUFACTURER} ${Build.MODEL}".take(120))
            .put("battery_percent", batteryPercent)
            .put("is_mocked", isMocked)
        val request = Request.Builder()
            .url("$BASE_URL/rest/v1/collector_locations?on_conflict=id")
            .header("apikey", PUBLISHABLE_KEY)
            .header("Authorization", "Bearer ${session.accessToken}")
            .header("Prefer", "resolution=ignore-duplicates,return=minimal")
            .post(payload.toString().toRequestBody(jsonType))
            .build()
        executeNoBody(request)
    }

    private fun execute(request: Request): JSONObject {
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IllegalStateException(apiError(text, response.code))
            return JSONObject(text)
        }
    }

    private fun executeArray(request: Request): JSONArray {
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IllegalStateException(apiError(text, response.code))
            return JSONArray(text)
        }
    }

    private fun executeNoBody(request: Request) {
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IllegalStateException(apiError(text, response.code))
        }
    }

    private fun apiError(body: String, code: Int): String {
        return try {
            val json = JSONObject(body)
            json.optString("message", json.optString("msg", json.optString("error_description", "Erro HTTP $code")))
        } catch (_: Exception) { "Erro HTTP $code ao comunicar com o APIPAX." }
    }
}
