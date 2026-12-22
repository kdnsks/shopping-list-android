package ru.kdnsks.shoppinglist.android

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

@Composable
fun CreateListButton(token: String, onCreated: () -> Unit) {
    var dialogOpen by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Button(onClick = {
        name = ""
        error = null
        dialogOpen = true
    }) {
        Text("Новый список")
    }

    if (dialogOpen) {
        AlertDialog(
            onDismissRequest = { if (!saving) dialogOpen = false },
            title = { Text("Новый список") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        error = null
                    },
                    label = { Text("Название списка") },
                    singleLine = true,
                    enabled = !saving,
                    isError = error != null,
                    supportingText = {
                        Text(error ?: "Введите название, например «На выходные»")
                    }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank() && !saving,
                    onClick = {
                        if (!saving) {
                            saving = true
                            error = null
                            val listName = name.trim()

                            scope.launch {
                                try {
                                    createShoppingList(token, listName)
                                    dialogOpen = false
                                    onCreated()
                                } catch (e: IOException) {
                                    error = e.localizedMessage ?: "Не удалось создать список"
                                } finally {
                                    saving = false
                                }
                            }
                        }
                    }
                ) {
                    Text(if (saving) "Сохранение…" else "Создать")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !saving,
                    onClick = { dialogOpen = false }
                ) {
                    Text("Отмена")
                }
            }
        )
    }
}

private suspend fun createShoppingList(token: String, name: String) {
    withContext(Dispatchers.IO) {
        val url = URL("http://10.0.2.2:8080/api/lists")
        val connection = url.openConnection() as HttpURLConnection

        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Content-Type", "application/json")

            val body = JSONObject().put("name", name)
            connection.outputStream.bufferedWriter(Charsets.UTF_8).use {
                it.write(body.toString())
            }

            val status = connection.responseCode
            if (status != 201) {
                throw IOException("Не удалось создать список. HTTP $status")
            }
        } finally {
            connection.disconnect()
        }
    }
}