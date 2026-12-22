package ru.kdnsks.shoppinglist.android

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

class SessionViewModel : ViewModel() {
    var token by mutableStateOf<String?>(null)
        private set

    fun onLoginSuccess(value: String) {
        token = value
    }

    fun logout() {
        token = null
    }
}