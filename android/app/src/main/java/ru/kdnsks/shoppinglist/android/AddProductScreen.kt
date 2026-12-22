package ru.kdnsks.shoppinglist.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONException

private data class ProductCategory(val id: Long, val name: String)

private suspend fun loadCategories(token: String): List<ProductCategory> =
    withContext(Dispatchers.IO) {
        val url = URL("http://10.0.2.2:8080/api/categories")
        val connection = url.openConnection() as HttpURLConnection

        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Accept", "application/json")

            val status = connection.responseCode
            if (status != 200) {
                throw IOException("Не удалось загрузить категории. HTTP $status")
            }

            val response = connection.inputStream
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val array = JSONArray(response)

            List(array.length()) { index ->
                val row = array.getJSONObject(index)
                ProductCategory(row.getLong("id"), row.getString("name"))
            }
        } finally {
            connection.disconnect()
        }
    }
private suspend fun saveProduct(
    token: String,
    listId: Long,
    productId: Long?,
    body: JSONObject
) = withContext(Dispatchers.IO) {
    val path = if (productId == null) "/api/lists/$listId/items" else "/api/items/$productId"
    val url = URL("http://10.0.2.2:8080$path")
        val connection = url.openConnection() as HttpURLConnection

        try {
            connection.requestMethod = if (productId == null) "POST" else "PUT"
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Content-Type", "application/json")

            connection.outputStream.bufferedWriter(Charsets.UTF_8).use {
                it.write(body.toString())
            }

            val status = connection.responseCode
            val expectedStatus = if (productId == null) 201 else 200
            if (status != expectedStatus) {
                throw IOException("Не удалось сохранить товар. HTTP $status")
            }
        } finally {
            connection.disconnect()
        }
    }

@Composable
fun AddProductScreen(
    token: String,
    listId: Long,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    product: ProductRow? = null
) {
    var name by rememberSaveable(product?.id) { mutableStateOf(product?.name.orEmpty()) }
    var quantity by rememberSaveable(product?.id) { mutableStateOf(product?.quantity ?: "1") }
    var unit by rememberSaveable(product?.id) { mutableStateOf(product?.unit ?: "шт") }
    var price by rememberSaveable(product?.id) { mutableStateOf(product?.price.orEmpty()) }
    var menuOpen by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var categories by remember(token) { mutableStateOf(emptyList<ProductCategory>()) }
    var categoryId by rememberSaveable(product?.id) { mutableStateOf(product?.categoryId) }
    var categoryMenuOpen by remember { mutableStateOf(false) }
    var categoriesLoading by remember { mutableStateOf(true) }
    var categoryError by remember { mutableStateOf<String?>(null) }
    var categoryAttempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(token, categoryAttempt) {
        categoriesLoading = true
        categoryError = null
        try {
            categories = loadCategories(token)
        } catch (e: IOException) {
            categoryError = e.localizedMessage ?: "Не удалось загрузить категории"
        } catch (e: JSONException) {
            categoryError = "Не удалось прочитать категории из ответа сервера"
        } finally {
            categoriesLoading = false
        }
    }
    val quantityText = quantity.trim().replace(',', '.')
    val priceText = price.trim().replace(',', '.')
    val quantityValid = (quantityText.toBigDecimalOrNull()?.signum() ?: 0) > 0
    val priceValid = priceText.isEmpty() ||
            (priceText.toBigDecimalOrNull()?.signum() ?: -1) >= 0
    val formValid = name.isNotBlank() && quantityValid && priceValid

    BackHandler { if (!saving) onBack() }

    Column(
        modifier = Modifier.fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack, enabled = !saving) { Text("← К списку") }
        Text(
            text = if (product == null) "Новый товар" else "Редактирование товара",
            style = MaterialTheme.typography.headlineMedium
        )

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Название товара") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = quantity,
            onValueChange = { quantity = it },
            label = { Text("Количество") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Box {
            OutlinedButton(onClick = { menuOpen = true }) {
                Text("Единица измерения: $unit ▾")
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                listOf("шт", "уп", "кг", "г", "л", "мл").forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option) },
                        onClick = {
                            unit = option
                            menuOpen = false
                        }
                    )
                }
            }
        }

        OutlinedTextField(
            value = price,
            onValueChange = { price = it },
            label = { Text("Цена за единицу, ₽") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Box {
            val selectedName = categories.firstOrNull { it.id == categoryId }?.name

            OutlinedButton(
                onClick = { categoryMenuOpen = true },
                enabled = !saving && !categoriesLoading && categoryError == null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (categoriesLoading) "Загрузка категорий…"
                    else "Категория: ${selectedName ?: "Без категории"} ▾"
                )
            }

            DropdownMenu(
                expanded = categoryMenuOpen,
                onDismissRequest = { categoryMenuOpen = false }
            ) {
                DropdownMenuItem(
                    text = { Text("Без категории") },
                    onClick = {
                        categoryId = null
                        categoryMenuOpen = false
                    }
                )
                categories.forEach { category ->
                    DropdownMenuItem(
                        text = { Text(category.name) },
                        onClick = {
                            categoryId = category.id
                            categoryMenuOpen = false
                        }
                    )
                }
            }
        }

        categoryError?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { categoryAttempt++ }) {
                Text("Загрузить категории ещё раз")
            }
        }

        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        Button(
            enabled = formValid && !saving,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                if (!saving) {
                    saving = true
                    error = null
                    val body = JSONObject()
                        .put("name", name.trim())
                        .put("quantity", quantityText)
                        .put("unit", unit)
                    body.put("price", if (priceText.isEmpty()) JSONObject.NULL else priceText)
                    body.put("categoryId", categoryId ?: JSONObject.NULL)

                    scope.launch {
                        try {
                            saveProduct(token, listId, product?.id, body)
                            onSaved()
                        } catch (e: IOException) {
                            error = e.localizedMessage ?: "Не удалось связаться с сервером"
                        } finally {
                            saving = false
                        }
                    }
                }
            }
        ) {
            Text(if (saving) "Сохранение…" else "Сохранить")
        }
    }
}