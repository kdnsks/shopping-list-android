package ru.kdnsks.shoppinglist.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import androidx.compose.runtime.saveable.rememberSaveable

private data class ShoppingListRow(
    val id: Long,
    val name: String,
    val itemsCount: Int,
    val total: String
)

private suspend fun loadLists(token: String): List<ShoppingListRow> =
    withContext(Dispatchers.IO) {
        val url = URL("http://10.0.2.2:8080/api/lists")
        val connection = url.openConnection() as HttpURLConnection

        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Authorization", "Bearer $token")

            val status = connection.responseCode
            if (status !in 200..299) {
                throw IOException("Сервер вернул ошибку HTTP $status")
            }

            val response = connection.inputStream
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val array = JSONArray(response)

            List(array.length()) { index ->
                val row = array.getJSONObject(index)
                ShoppingListRow(
                    id = row.getLong("id"),
                    name = row.getString("name"),
                    itemsCount = row.getInt("itemsCount"),
                    total = row.getString("total")
                )
            }
        } finally {
            connection.disconnect()
        }
    }

@Composable
fun ListsScreen(token: String) {
    var selectedListId by rememberSaveable(token) { mutableStateOf<Long?>(null) }
    var selectedListName by rememberSaveable(token) { mutableStateOf("") }

    val openListId = selectedListId
    if (openListId != null) {
        ListDetailsScreen(
            token = token,
            listId = openListId,
            listName = selectedListName,
            onBack = {
                selectedListId = null
                selectedListName = ""
            }
        )
        return
    }
    var lists by remember(token) { mutableStateOf(emptyList<ShoppingListRow>()) }
    var loading by remember(token) { mutableStateOf(true) }
    var error by remember(token) { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(token, attempt) {
        loading = true
        error = null
        try {
            lists = loadLists(token)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            error = e.localizedMessage ?: "Не удалось связаться с сервером"
        } catch (e: JSONException) {
            error = "Не удалось прочитать список из ответа сервера"
        } finally {
            loading = false
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Мои списки", style = MaterialTheme.typography.headlineLarge)
        CreateListButton(
            token = token,
            onCreated = { attempt++ }
        )
        when {
            loading -> CircularProgressIndicator()

            error != null -> {
                Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { attempt++ }) {
                    Text("Повторить")
                }
            }

            lists.isEmpty() -> Text("У вас пока нет списков покупок")

            else -> LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(lists, key = { it.id }) { list ->
                    Card(
                        onClick = {
                            selectedListName = list.name
                            selectedListId = list.id
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(list.name, style = MaterialTheme.typography.titleMedium)
                            Text("Позиций: ${list.itemsCount}")
                            Text("Итого: ${list.total} ₽")
                        }
                    }
                }
            }
        }
    }
}