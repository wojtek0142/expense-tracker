package com.example.expense_tracker.data.remote

import com.example.expense_tracker.data.local.datastore.Account
import com.example.expense_tracker.data.local.datastore.AuthStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Błąd komunikacji z serwerem. code = kod HTTP (0 = brak połączenia). */
class ApiException(val code: Int, message: String) : Exception(message) {
    val isUnauthorized: Boolean get() = code == 401
}

data class LoginResult(val token: String, val account: Account)

/** Pozycja wysyłana do AI (wynik lokalnego parsera). */
data class AiItemIn(val name: String, val quantity: Double, val totalPrice: Double)

data class AiItemOut(
    val rawName: String,
    val name: String,
    val quantity: Double,
    val totalPrice: Double,
    val category: String?
)

data class AiReceiptResult(
    val storeName: String?,
    val total: Double?,
    val items: List<AiItemOut>,
    val model: String
)

/**
 * Klient REST serwera (OkHttp + wbudowany w Androida org.json – bez dodatkowych bibliotek).
 * Token zalogowanego użytkownika jest dołączany jako "Authorization: Bearer ...".
 * Odpowiedź 401 = sesja nieważna -> wylogowanie lokalne.
 */
@Singleton
class ApiClient @Inject constructor(
    private val http: OkHttpClient,
    private val authStore: AuthStore
) {
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    // ---------- logowanie ----------
    suspend fun login(email: String, password: String): LoginResult =
        parseLogin(post("/auth/login", JSONObject().put("email", email).put("password", password), auth = false))

    suspend fun register(email: String, password: String, displayName: String): LoginResult =
        parseLogin(
            post(
                "/auth/register",
                JSONObject().put("email", email).put("password", password).put("displayName", displayName),
                auth = false
            )
        )

    // ---------- synchronizacja ----------
    suspend fun syncPush(payload: JSONObject): JSONObject = post("/sync/push", payload)

    suspend fun syncPull(since: Long): JSONObject = get("/sync/pull?since=$since")

    // ---------- AI ----------
    suspend fun enhanceReceipt(
        lines: List<String>,
        items: List<AiItemIn>,
        categories: List<String>
    ): AiReceiptResult {
        val body = JSONObject()
            .put("lines", JSONArray(lines))
            .put("items", JSONArray(items.map {
                JSONObject().put("name", it.name).put("quantity", it.quantity).put("total_price", it.totalPrice)
            }))
            .put("categories", JSONArray(categories))

        val json = post("/receipts/enhance", body)
        return try {
            val arr = json.getJSONArray("items")
            AiReceiptResult(
                storeName = json.optStringOrNull("store_name"),
                total = if (json.isNull("total")) null else json.getDouble("total"),
                model = json.optString("model", "AI"),
                items = (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    AiItemOut(
                        rawName = o.optString("raw_name"),
                        name = o.getString("name"),
                        quantity = o.optDouble("quantity", 1.0),
                        totalPrice = o.getDouble("total_price"),
                        category = o.optStringOrNull("category")
                    )
                }
            )
        } catch (e: JSONException) {
            throw ApiException(0, "Niepoprawna odpowiedź serwera AI")
        }
    }

    // ---------- HTTP ----------
    private suspend fun get(path: String): JSONObject = execute(newRequest(path, auth = true).get())

    private suspend fun post(path: String, body: JSONObject, auth: Boolean = true): JSONObject =
        execute(newRequest(path, auth).post(body.toString().toRequestBody(jsonType)))

    private suspend fun newRequest(path: String, auth: Boolean): Request.Builder {
        val builder = Request.Builder().url(authStore.serverUrl() + path)
        if (auth) {
            val token = authStore.token() ?: throw ApiException(401, "Nie jesteś zalogowany")
            builder.header("Authorization", "Bearer $token")
        }
        return builder
    }

    private suspend fun execute(builder: Request.Builder): JSONObject = withContext(Dispatchers.IO) {
        val response = try {
            http.newCall(builder.build()).execute()
        } catch (e: IOException) {
            throw ApiException(0, "Brak połączenia z serwerem (${e.message ?: "timeout"})")
        } catch (e: IllegalArgumentException) {
            throw ApiException(0, "Niepoprawny adres serwera")
        }

        response.use { res ->
            val text = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                if (res.code == 401) authStore.clearLogin() // token wygasł albo jest nieważny
                throw ApiException(res.code, errorMessage(res.code, text))
            }
            try {
                JSONObject(text.ifBlank { "{}" })
            } catch (e: JSONException) {
                throw ApiException(res.code, "Niepoprawna odpowiedź serwera")
            }
        }
    }

    /** FastAPI zwraca błędy jako {"detail": "..."}. */
    private fun errorMessage(code: Int, body: String): String {
        val detail = runCatching { JSONObject(body).opt("detail") }.getOrNull()
        return when (detail) {
            is String -> detail
            null -> "Błąd serwera ($code)"
            else -> "Niepoprawne dane ($code)"
        }
    }

    private fun parseLogin(json: JSONObject): LoginResult {
        val user = json.getJSONObject("user")
        return LoginResult(
            token = json.getString("access_token"),
            account = Account(
                userId = user.getString("id"),
                email = user.getString("email"),
                displayName = user.optString("displayName"),
                isAdmin = user.optBoolean("is_admin", false)
            )
        )
    }
}

internal fun JSONObject.optStringOrNull(key: String): String? =
    if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }