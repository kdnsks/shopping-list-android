package ru.kdnsks.shoppinglist.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import androidx.compose.material3.Checkbox
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextDecoration
import kotlinx.coroutines.launch
import org.json.JSONObject

private data class ProductRow(
    val id: Long,
    val name: String,
    val category: String,
    val quantity: String,
    val unit: String,
    val lineTotal: String?,
    val purchased: Boolean
)

private suspend fun loadProducts(token: String, listId: Long): List<ProductRow> =
    withContext(Dispatchers.IO) {
        val url = URL("http://10.0.2.2:8080/api/lists/$listId/items")
        val connection = url.openConnection() as HttpURLConnection

        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Accept", "application/json")

            val status = connection.responseCode
            if (status !in 200..299) {
                throw IOException("Не удалось загрузить товары. HTTP $status")
            }

            val response = connection.inputStream
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val array = JSONArray(response)

            List(array.length()) { index ->
                val row = array.getJSONObject(index)
                ProductRow(
                    id = row.getLong("id"),
                    name = row.getString("name"),
                    category = row.optString("categoryName", "Без категории"),
                    quantity = row.getString("quantity"),
                    unit = row.getString("unit"),
                    lineTotal = if (row.isNull("lineTotal")) null else row.getString("lineTotal"),
                    purchased = row.getBoolean("purchased")
                )
            }
        } finally {
            connection.disconnect()
        }
    }
private suspend fun setProductPurchased(
    token: String,
    productId: Long,
    purchased: Boolean
) {
    withContext(Dispatchers.IO) {
        val url = URL("http://10.0.2.2:8080/api/items/$productId/purchased")
        val connection = url.openConnection() as HttpURLConnection

        try {
            connection.requestMethod = "PATCH"
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Content-Type", "application/json")

            val body = JSONObject().put("purchased", purchased)
            connection.outputStream.bufferedWriter(Charsets.UTF_8).use {
                it.write(body.toString())
            }

            val status = connection.responseCode
            if (status != 200) {
                throw IOException("Не удалось изменить отметку. HTTP $status")
            }
        } finally {
            connection.disconnect()
        }
    }
}
@Composable
fun ListDetailsScreen(
    token: String,
    listId: Long,
    listName: String,
    onBack: () -> Unit
) {
    var products by remember(listId) { mutableStateOf(emptyList<ProductRow>()) }
    var loading by remember(listId) { mutableStateOf(true) }
    var error by remember(listId) { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    var updating by remember(listId) { mutableStateOf(false) }
    var updateError by remember(listId) { mutableStateOf<String?>(null) }

    fun changePurchased(productId: Long, checked: Boolean) {
        if (updating || loading) return

        updating = true
        updateError = null
        scope.launch {
            try {
                setProductPurchased(token, productId, checked)
            } catch (e: IOException) {
                updateError = e.localizedMessage ?: "Не удалось связаться с сервером"
            } finally {
                // Перечитываем фактическую отметку, в том числе после сбоя связи.
                loading = true
                attempt++
                updating = false
            }
        }
    }
    var addingProduct by remember(listId) { mutableStateOf(false) }

    if (addingProduct) {
        AddProductScreen(
            token = token,
            listId = listId,
            onBack = { addingProduct = false },
            onSaved = {
                addingProduct = false
                attempt++
            }
        )
        return
    }
    BackHandler(onBack = onBack)

    LaunchedEffect(token, listId, attempt) {
        loading = true
        error = null
        try {
            products = loadProducts(token, listId)
        } catch (e: IOException) {
            error = e.localizedMessage ?: "Сервер недоступен"
        } catch (e: JSONException) {
            error = "Не удалось прочитать данные товара"
        } finally {
            loading = false
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack) { Text("← Мои списки") }
        Text(listName, style = MaterialTheme.typography.headlineMedium)

        Button(onClick = { addingProduct = true }) {
            Text("Добавить товар")
        }
        updateError?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.error)
        }
        when {
            loading -> CircularProgressIndicator()
            error != null -> {
                Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { attempt++ }) { Text("Повторить") }
            }
            products.isEmpty() -> Text("В этом списке пока нет товаров")
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                products.groupBy { it.category }.forEach { (category, rows) ->
                    item { Text(category, style = MaterialTheme.typography.titleMedium) }
                    rows.sortedBy { it.purchased }.forEach { product ->
                        item(key = product.id) {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = product.purchased,
                                        enabled = !updating,
                                        onCheckedChange = { checked ->
                                            changePurchased(product.id, checked)
                                        }
                                    )

                                    Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                                        Text(
                                            text = product.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            textDecoration = if (product.purchased) {
                                                TextDecoration.LineThrough
                                            } else {
                                                TextDecoration.None
                                            }
                                        )
                                        Text("Количество: ${product.quantity} ${product.unit}")
                                        Text(product.lineTotal?.let { "Стоимость: $it ₽" } ?: "Цена не указана")
                                        if (product.purchased) Text("Куплено")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}