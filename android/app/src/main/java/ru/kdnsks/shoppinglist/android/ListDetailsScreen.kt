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
import androidx.compose.runtime.saveable.rememberSaveable
import android.os.SystemClock
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import androidx.compose.foundation.clickable

data class ProductRow(
    val id: Long,
    val name: String,
    val category: String,
    val categoryId: Long?,
    val quantity: String,
    val unit: String,
    val price: String?,
    val lineTotal: String?,
    val purchased: Boolean
) : java.io.Serializable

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
                    categoryId = if (row.isNull("categoryId")) null else row.getLong("categoryId"),
                    price = if (row.isNull("price")) null else row.getString("price"),
                    lineTotal = if (row.isNull("lineTotal")) null else row.getString("lineTotal"),
                    purchased = row.getBoolean("purchased")
                )
            }
        } finally {
            connection.disconnect()
        }
    }
private suspend fun deleteProduct(token: String, productId: Long) {
    withContext(Dispatchers.IO) {
        val url = URL("http://10.0.2.2:8080/api/items/$productId")
        val connection = url.openConnection() as HttpURLConnection

        try {
            connection.requestMethod = "DELETE"
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("Authorization", "Bearer $token")

            val status = connection.responseCode
            if (status != 204) {
                throw IOException("Не удалось удалить товар. HTTP $status")
            }
        } finally {
            connection.disconnect()
        }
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
    var collapsedCategories by rememberSaveable(listId) {
        mutableStateOf(arrayListOf<String>())
    }
    val scope = rememberCoroutineScope()
    var updating by remember(listId) { mutableStateOf(false) }
    var updateError by remember(listId) { mutableStateOf<String?>(null) }
    var pendingId by rememberSaveable(listId) { mutableStateOf<Long?>(null) }
    var pendingName by rememberSaveable(listId) { mutableStateOf("") }
    var deleteAt by rememberSaveable(listId) { mutableLongStateOf(0L) }
    var deleting by remember { mutableStateOf(false) }

    fun beginDelete(product: ProductRow) {
        if (pendingId != null || updating || loading) return

        updateError = null
        pendingName = product.name
        deleteAt = SystemClock.elapsedRealtime() + 5_000L
        pendingId = product.id
    }

    LaunchedEffect(listId, pendingId) {
        val id = pendingId ?: return@LaunchedEffect
        delay((deleteAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L))

        deleting = true
        try {
            deleteProduct(token, id)
            products = products.filterNot { it.id == id }
        } catch (e: IOException) {
            updateError = e.localizedMessage ?: "Не удалось удалить товар"
        } finally {
            pendingId = null
            pendingName = ""
            deleting = false
            attempt++
        }
    }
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
    var addingProduct by rememberSaveable(listId) { mutableStateOf(false) }
    var editingProduct by rememberSaveable(listId) { mutableStateOf<ProductRow?>(null) }

    if (addingProduct || editingProduct != null) {
        AddProductScreen(
            token = token,
            listId = listId,
            product = editingProduct,
            onBack = {
                addingProduct = false
                editingProduct = null
            },
            onSaved = {
                addingProduct = false
                editingProduct = null
                attempt++
            }
        )
        return
    }
    BackHandler {
        if (pendingId == null) {
            onBack()
        }
    }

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
        TextButton(
            onClick = onBack,
            enabled = pendingId == null
        ) {
            Text("← Мои списки")
        }

        Text(listName, style = MaterialTheme.typography.headlineMedium)

        Button(
            onClick = { addingProduct = true },
            enabled = pendingId == null
        ) {
            Text("Добавить товар")
        }
        if (pendingId != null) {
            Snackbar(
                action = {
                    if (!deleting) {
                        TextButton(onClick = {
                            pendingId = null
                            pendingName = ""
                        }) {
                            Text("Отменить", color = MaterialTheme.colorScheme.inversePrimary)
                        }
                    }
                }
            ) {
                Text(
                    if (deleting) "Удаляем «$pendingName»…"
                    else "Товар «$pendingName» убран из списка"
                )
            }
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
                products.filterNot { it.id == pendingId }
                    .groupBy { it.category }
                    .forEach categoryGroup@{ (category, rows) ->
                        val isCollapsed = category in collapsedCategories

                        item(key = "category:$category") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(
                                        onClickLabel = if (isCollapsed) {
                                            "Развернуть категорию"
                                        } else {
                                            "Свернуть категорию"
                                        }
                                    ) {
                                        val updated = ArrayList(collapsedCategories)
                                        if (isCollapsed) {
                                            updated.remove(category)
                                        } else {
                                            updated.add(category)
                                        }
                                        collapsedCategories = updated
                                    }
                                    .padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "$category (${rows.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(if (isCollapsed) "▸" else "▾")
                            }
                        }

                        if (isCollapsed) return@categoryGroup
                    rows.sortedBy { it.purchased }.forEach { product ->
                        item(key = product.id) {
                            var dragX by remember(product.id) { mutableFloatStateOf(0f) }
                            val threshold = with(LocalDensity.current) { 80.dp.toPx() }
                            val dragState = rememberDraggableState { delta ->
                                dragX = (dragX + delta).coerceIn(-threshold * 1.5f, 0f)
                            }
                            Card(
                                onClick = { editingProduct = product },
                                enabled = !updating && pendingId == null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .offset { IntOffset(dragX.roundToInt(), 0) }
                                    .draggable(
                                        state = dragState,
                                        orientation = Orientation.Horizontal,
                                        enabled = pendingId == null && !updating,
                                        onDragStopped = {
                                            val swiped = dragX <= -threshold
                                            dragX = 0f
                                            if (swiped) beginDelete(product)
                                        }
                                    )
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = product.purchased,
                                        enabled = !updating && pendingId == null,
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