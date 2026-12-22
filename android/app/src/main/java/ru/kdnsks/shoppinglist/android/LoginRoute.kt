package ru.kdnsks.shoppinglist.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

@Composable
fun LoginRoute(session: SessionViewModel, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val token = session.token
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun authenticate(email: String, password: String, register: Boolean) {
        if (loading) return

        loading = true
        error = null
        scope.launch {
            try {
                val token = requestToken(email, password, register)
                session.onLoginSuccess(token)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                error = e.localizedMessage ?: "Не удалось связаться с сервером"
            } catch (e: org.json.JSONException) {
                error = "Не удалось прочитать токен из ответа сервера"
            } finally {
                loading = false
            }
        }
    }
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (token != null) {
            ListsScreen(
                token = token.orEmpty(),
                onLogout = session::logout
            )
        } else {
            LoginScreen(
                busy = loading,
                onLogin = { email, password -> authenticate(email, password, false) },
                onRegister = { email, password -> authenticate(email, password, true) }
            )
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.BottomCenter))
            }
            error?.let { message ->
                Text(message, modifier = Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

private suspend fun requestToken(email: String, password: String, register: Boolean): String =
    withContext(Dispatchers.IO) {
        val action = if (register) "register" else "login"
        val url = URL("http://10.0.2.2:8080/api/auth/$action")
        val connection = url.openConnection() as HttpURLConnection

        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")

            val body = JSONObject()
                .put("email", email)
                .put("password", password)

            connection.outputStream.bufferedWriter(Charsets.UTF_8).use {
                it.write(body.toString())
            }

            when (val status = connection.responseCode) {
                in 200..299 -> {
                    val response = connection.inputStream
                        .bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val token = JSONObject(response).getString("token")
                    if (token.isBlank()) throw IOException("Сервер вернул пустой токен")
                    token
                }
                400 -> throw IOException("Проверь формат почты и введённые данные")
                409 -> throw IOException("Эта почта уже зарегистрирована. Нажми «Войти».")
                401 -> throw IOException("Проверь почту и пароль")
                else -> throw IOException("Сервер вернул ошибку HTTP $status")
            }
        } finally {
            connection.disconnect()
        }
    }