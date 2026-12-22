package ru.kdnsks.shoppinglist.android

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

private data class ShoppingListRow(
    val id: Long,
    val name: String,
    val itemsCount: Int,
    val total: String,
    val budget: String?
)

private fun openListsConnection(url: String, token: String): HttpURLConnection =
    (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 10_000
        setRequestProperty("Accept", "application/json")
        setRequestProperty("Authorization", "Bearer $token")
    }

private const val LISTS_URL = "http://10.0.2.2:8080/api/lists"

private suspend fun loadLists(token: String): List<ShoppingListRow> =
    withContext(Dispatchers.IO) {
        val connection = openListsConnection(LISTS_URL, token)
        try {
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("Ошибка загрузки: HTTP $status")
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val array = JSONArray(body)
            List(array.length()) { index ->
                val row = array.getJSONObject(index)
                ShoppingListRow(
                    id = row.getLong("id"),
                    name = row.getString("name"),
                    itemsCount = row.getInt("itemsCount"),
                    total = row.getString("total"),
                    budget = if (row.isNull("budget")) null else row.getString("budget")
                )
            }
        } finally {
            connection.disconnect()
        }
    }

private suspend fun deleteShoppingList(token: String, listId: Long) {
    withContext(Dispatchers.IO) {
        val connection = openListsConnection("$LISTS_URL/$listId", token)
        try {
            connection.requestMethod = "DELETE"
            val status = connection.responseCode
            if (status != 204 && status != 404) throw IOException("Ошибка удаления: HTTP $status")
        } finally {
            connection.disconnect()
        }
    }
}

@Composable
fun ListsScreen(token: String, onLogout: () -> Unit) {
    var selectedListId by rememberSaveable(token) { mutableStateOf<Long?>(null) }
    var selectedListName by rememberSaveable(token) { mutableStateOf("") }

    val openId = selectedListId
    if (openId != null) {
        ListDetailsScreen(
            token = token,
            listId = openId,
            listName = selectedListName,
            onBack = { selectedListId = null }
        )
        return
    }

    var lists by remember(token) { mutableStateOf(emptyList<ShoppingListRow>()) }
    var loading by remember(token) { mutableStateOf(true) }
    var loadError by remember(token) { mutableStateOf<String?>(null) }
    var deleteError by remember(token) { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    var pendingId by rememberSaveable(token) { mutableStateOf<Long?>(null) }
    var pendingName by rememberSaveable(token) { mutableStateOf("") }
    var deleteAt by rememberSaveable(token) { mutableLongStateOf(0L) }
    var deleting by remember { mutableStateOf(false) }

    BackHandler(enabled = pendingId != null) {
        // Остаёмся на экране, пока доступна отмена или выполняется запрос.
    }

    LaunchedEffect(token, attempt) {
        loading = true
        loadError = null
        try {
            lists = loadLists(token)
        } catch (e: IOException) {
            loadError = e.localizedMessage ?: "Не удалось связаться с сервером"
        } catch (e: JSONException) {
            loadError = "Не удалось прочитать списки из ответа сервера"
        }
        loading = false
    }

    LaunchedEffect(token, pendingId) {
        val id = pendingId ?: return@LaunchedEffect
        delay((deleteAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
        deleting = true
        try {
            deleteShoppingList(token, id)
            lists = lists.filterNot { it.id == id }
        } catch (e: IOException) {
            deleteError = e.localizedMessage ?: "Не удалось удалить список"
        }
        deleting = false
        pendingId = null
        pendingName = ""
        attempt++
    }

    val visibleLists = lists.filterNot { it.id == pendingId }
    Column(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Мои списки",
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.weight(1f)
            )

            TextButton(
                onClick = onLogout,
                enabled = pendingId == null
            ) {
                Text("Выйти")
            }
        }

        if (pendingId == null) {
            CreateListButton(token = token, onCreated = { attempt++ })
        } else {
            Snackbar(
                action = {
                    if (!deleting) {
                        TextButton(onClick = { pendingId = null }) {
                            Text("Отменить", color = MaterialTheme.colorScheme.inversePrimary)
                        }
                    }
                }
            ) {
                Text(if (deleting) "Удаляем список «$pendingName»…" else "Список «$pendingName» убран")
            }
        }

        deleteError?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        when {
            loading -> CircularProgressIndicator()
            loadError != null -> {
                Text(loadError.orEmpty(), color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { attempt++ }) { Text("Повторить") }
            }
            visibleLists.isEmpty() -> Text("У вас пока нет списков покупок")
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(visibleLists, key = { it.id }) { list ->
                    Card(
                        enabled = pendingId == null,
                        onClick = {
                            selectedListName = list.name
                            selectedListId = list.id
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = list.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                if (pendingId == null) {
                                    ListActionsMenu(
                                        token = token,
                                        listId = list.id,
                                        listName = list.name,
                                        budget = list.budget,
                                        onDeleteConfirmed = {
                                            deleteError = null
                                            pendingName = list.name
                                            deleteAt = SystemClock.elapsedRealtime() + 5_000L
                                            pendingId = list.id
                                        },
                                        onChanged = { attempt++ }
                                    )
                                }
                            }
                            Text("Позиций: ${list.itemsCount}")
                            Text("Итого: ${list.total} ₽")
                        }
                    }
                }
            }
        }
    }
}
