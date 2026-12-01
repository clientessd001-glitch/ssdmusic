package com.app.musica

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class AuthSession(
    val login: String,
    val nome: String,
    val vencimento: String,
    val isOfflineGrace: Boolean = false
)

sealed class AuthResult {
    data class Success(val session: AuthSession) : AuthResult()
    data class Error(val message: String) : AuthResult()
}

object AuthManager {
    const val FIREBASE_BASE_URL = "https://ssd-music-default-rtdb.firebaseio.com"

    private const val PREFS = "ssd_music_auth"
    private const val KEY_LOGIN = "login"
    private const val KEY_SENHA = "senha"
    private const val KEY_NOME = "nome"
    private const val KEY_VENCIMENTO = "vencimento"
    private const val KEY_LAST_CHECK = "last_check_ms"

    // Permite ouvir músicas baixadas offline por até 7 dias sem internet
    private const val OFFLINE_GRACE_MS = 7L * 24L * 60L * 60L * 1000L

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    @SuppressLint("HardwareIds")
    fun getDeviceId(context: Context): String {
        return Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?.takeIf { it.isNotBlank() }
            ?: "unknown-device"
    }

    private fun normalizeKey(raw: String): String {
        return raw.trim().replace(Regex("[^a-zA-Z0-9]"), "")
    }

    private fun todayIso(): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }

    fun formatDateBr(isoDate: String): String {
        val parts = isoDate.split("-")
        return if (parts.size == 3) "${parts[2]}/${parts[1]}/${parts[0]}" else isoDate
    }

    private fun isExpired(vencimentoIso: String): Boolean {
        if (vencimentoIso.isBlank()) return false
        return todayIso() > vencimentoIso.trim()
    }

    fun loadLocalSession(context: Context): AuthSession? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val login = prefs.getString(KEY_LOGIN, null) ?: return null
        val nome = prefs.getString(KEY_NOME, "") ?: ""
        val venc = prefs.getString(KEY_VENCIMENTO, "") ?: ""
        return AuthSession(login = login, nome = nome, vencimento = venc)
    }

    private fun saveLocalSession(context: Context, login: String, senha: String, nome: String, vencimento: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_LOGIN, login)
            .putString(KEY_SENHA, senha)
            .putString(KEY_NOME, nome)
            .putString(KEY_VENCIMENTO, vencimento)
            .putLong(KEY_LAST_CHECK, System.currentTimeMillis())
            .apply()
    }

    fun logout(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    // Sinal leve de presença (Online) com ?print=silent para não retornar JSON no download
    suspend fun sendHeartbeat(rawLogin: String) = withContext(Dispatchers.IO) {
        val key = normalizeKey(rawLogin)
        if (key.isBlank()) return@withContext
        val url = "${FIREBASE_BASE_URL.trimEnd('/')}/usuarios/$key.json?print=silent"
        runCatching {
            val patchJson = JSONObject().put("lastSeen", System.currentTimeMillis()).toString()
            val patchBody = patchJson.toRequestBody("application/json; charset=utf-8".toMediaType())
            client.newCall(Request.Builder().url(url).patch(patchBody).build()).execute().close()
        }
    }

    suspend fun login(context: Context, rawLogin: String, rawPassword: String): AuthResult = withContext(Dispatchers.IO) {
        val key = normalizeKey(rawLogin)
        val pass = rawPassword.trim()
        if (key.isBlank() || pass.isBlank()) {
            return@withContext AuthResult.Error("Informe seu telefone/login e sua senha.")
        }

        val deviceId = getDeviceId(context)
        val url = "${FIREBASE_BASE_URL.trimEnd('/')}/usuarios/$key.json"

        try {
            val body = client.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext AuthResult.Error("Erro ao conectar ao servidor (${response.code}).")
                }
                response.body?.string()?.trim()
            }

            if (body.isNullOrBlank() || body == "null") {
                return@withContext AuthResult.Error("Usuário não encontrado. Verifique o número digitado.")
            }

            val obj = JSONObject(body)
            val savedPass = obj.optString("senha", "").trim()
            val status = obj.optString("status", "ativo").trim().lowercase(Locale.ROOT)
            val vencimento = obj.optString("vencimento", "").trim()
            val nome = obj.optString("nome", "").trim()
            val savedDeviceId = obj.optString("deviceId", "").trim()

            if (savedPass != pass) {
                return@withContext AuthResult.Error("Senha incorreta.")
            }
            if (status != "ativo") {
                return@withContext AuthResult.Error("Seu acesso está bloqueado. Fale com o suporte SSD Music.")
            }
            if (isExpired(vencimento)) {
                return@withContext AuthResult.Error("Seu plano venceu em ${formatDateBr(vencimento)}. Renove para continuar.")
            }

            // Trava de 1 aparelho por conta (com ?print=silent)
            if (savedDeviceId.isBlank()) {
                val patchJson = JSONObject()
                    .put("deviceId", deviceId)
                    .put("lastSeen", System.currentTimeMillis())
                    .toString()
                val patchBody = patchJson.toRequestBody("application/json; charset=utf-8".toMediaType())
                val patchReq = Request.Builder().url("$url?print=silent").patch(patchBody).build()
                val ok = client.newCall(patchReq).execute().use { it.isSuccessful }
                if (!ok) {
                    return@withContext AuthResult.Error("Não foi possível vincular este aparelho. Tente novamente.")
                }
            } else if (savedDeviceId != deviceId) {
                return@withContext AuthResult.Error("Acesso já vinculado a outro aparelho. Peça a liberação ao suporte.")
            }

            saveLocalSession(context, key, pass, nome, vencimento)
            AuthResult.Success(AuthSession(login = key, nome = nome, vencimento = vencimento))
        } catch (_: Exception) {
            AuthResult.Error("Sem conexão com a internet para validar o acesso.")
        }
    }

    suspend fun verifyActiveSession(context: Context): AuthResult = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val login = prefs.getString(KEY_LOGIN, null)
        val senha = prefs.getString(KEY_SENHA, null)
        val nome = prefs.getString(KEY_NOME, "") ?: ""
        val vencimento = prefs.getString(KEY_VENCIMENTO, "") ?: ""
        val lastCheck = prefs.getLong(KEY_LAST_CHECK, 0L)

        if (login.isNullOrBlank() || senha.isNullOrBlank()) {
            return@withContext AuthResult.Error("")
        }

        when (val onlineCheck = login(context, login, senha)) {
            is AuthResult.Success -> onlineCheck
            is AuthResult.Error -> {
                val isNetworkError = onlineCheck.message.startsWith("Sem conexão") ||
                    onlineCheck.message.startsWith("Erro ao conectar")

                if (isNetworkError) {
                    val withinGrace = (System.currentTimeMillis() - lastCheck) <= OFFLINE_GRACE_MS
                    if (withinGrace && !isExpired(vencimento)) {
                        AuthResult.Success(
                            AuthSession(login = login, nome = nome, vencimento = vencimento, isOfflineGrace = true)
                        )
                    } else {
                        logout(context)
                        AuthResult.Error("Conecte-se à internet para validar seu plano.")
                    }
                } else {
                    logout(context)
                    onlineCheck
                }
            }
        }
    }
}
