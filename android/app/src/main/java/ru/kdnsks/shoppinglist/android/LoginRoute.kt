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

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (token != null) {
            ListsScreen(token = token.orEmpty())
        } else {
            LoginScreen(
                onLogin = { email, password ->
                    if (!loading) {
                        loading = true
                        error = null
                        scope.launch {
                            try {
                                session.onLoginSuccess(requestToken(email, password))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: IOException) {
                                error = e.localizedMessage ?: "Сервер недоступен"
                            } catch (e: org.json.JSONException) {
                                error = "Не удалось прочитать токен из ответа сервера"
                            } finally {
                                loading = false
                            }
                        }
                    }
                }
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

private suspend fun requestToken(email: String, password: String): String =
    withContext(Dispatchers.IO) {
        val url = URL("http://10.0.2.2:8080/api/auth/login")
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
                401 -> throw IOException("Проверь почту и пароль")
                else -> throw IOException("Сервер вернул ошибку HTTP $status")
            }
        } finally {
            connection.disconnect()
        }
    }