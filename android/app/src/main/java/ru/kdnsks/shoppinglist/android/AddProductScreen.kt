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

private suspend fun saveProduct(token: String, listId: Long, body: JSONObject) =
    withContext(Dispatchers.IO) {
        val url = URL("http://10.0.2.2:8080/api/lists/$listId/items")
        val connection = url.openConnection() as HttpURLConnection

        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Content-Type", "application/json")

            connection.outputStream.bufferedWriter(Charsets.UTF_8).use {
                it.write(body.toString())
            }

            val status = connection.responseCode
            if (status != 201) {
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
    onSaved: () -> Unit
) {
    var name by rememberSaveable { mutableStateOf("") }
    var quantity by rememberSaveable { mutableStateOf("1") }
    var unit by rememberSaveable { mutableStateOf("шт") }
    var price by rememberSaveable { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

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
        Text("Новый товар", style = MaterialTheme.typography.headlineMedium)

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
                    if (priceText.isNotEmpty()) body.put("price", priceText)

                    scope.launch {
                        try {
                            saveProduct(token, listId, body)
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