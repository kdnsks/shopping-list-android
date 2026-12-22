package ru.kdnsks.shoppinglist.android

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

@Composable
fun ListActionsMenu(
    token: String,
    listId: Long,
    listName: String,
    budget: String?,
    onDeleteConfirmed: () -> Unit,
    onChanged: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    var deleteDialogOpen by rememberSaveable(listId) { mutableStateOf(false) }
    var dialogOpen by rememberSaveable(listId) { mutableStateOf(false) }
    var newName by rememberSaveable(listId) { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Box {
        IconButton(
            onClick = { menuOpen = true },
            modifier = Modifier.semantics {
                contentDescription = "Действия со списком $listName"
            }
        ) {
            Text("⋮", style = MaterialTheme.typography.headlineSmall)
        }

        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false }
        ) {
            DropdownMenuItem(
                text = { Text("Переименовать") },
                onClick = {
                    menuOpen = false
                    newName = listName
                    error = null
                    dialogOpen = true
                }
            )

            DropdownMenuItem(
                text = { Text("Удалить список") },
                onClick = {
                    menuOpen = false
                    deleteDialogOpen = true
                }
            )
        }
    }
    if (deleteDialogOpen) {
        AlertDialog(
            onDismissRequest = { deleteDialogOpen = false },
            title = { Text("Удалить список?") },
            text = {
                Text("Список «$listName» будет удалён вместе со всеми его товарами.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteDialogOpen = false
                        onDeleteConfirmed()
                    }
                ) {
                    Text("Удалить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteDialogOpen = false }) {
                    Text("Отмена")
                }
            }
        )
    }
    if (dialogOpen) {
        AlertDialog(
            onDismissRequest = { if (!saving) dialogOpen = false },
            title = { Text("Переименовать список") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = {
                        newName = it
                        error = null
                    },
                    label = { Text("Название списка") },
                    singleLine = true,
                    enabled = !saving,
                    isError = error != null,
                    supportingText = { error?.let { Text(it) } }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !saving &&
                            newName.isNotBlank() &&
                            newName.trim() != listName,
                    onClick = {
                        if (!saving) {
                            saving = true
                            error = null
                            val nameToSave = newName.trim()
                            scope.launch {
                                try {
                                    renameShoppingList(token, listId, nameToSave, budget)
                                    dialogOpen = false
                                    onChanged()
                                } catch (e: IOException) {
                                    error = e.localizedMessage ?: "Не удалось сохранить название"
                                } finally {
                                    saving = false
                                }
                            }
                        }
                    }
                ) {
                    Text(if (saving) "Сохранение…" else "Сохранить")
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

private suspend fun renameShoppingList(
    token: String,
    listId: Long,
    name: String,
    budget: String?
) {
    withContext(Dispatchers.IO) {
        val url = URL("http://10.0.2.2:8080/api/lists/$listId")
        val connection = url.openConnection() as HttpURLConnection

        try {
            connection.requestMethod = "PUT"
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Content-Type", "application/json")

            val body = JSONObject()
                .put("name", name)
                .put("budget", budget ?: JSONObject.NULL)

            connection.outputStream.bufferedWriter(Charsets.UTF_8).use {
                it.write(body.toString())
            }

            val status = connection.responseCode
            if (status != 200) {
                throw IOException("Не удалось переименовать список. HTTP $status")
            }
        } finally {
            connection.disconnect()
        }
    }
}