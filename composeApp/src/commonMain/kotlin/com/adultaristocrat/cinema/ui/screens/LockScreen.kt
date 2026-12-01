package com.adultaristocrat.cinema.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.adultaristocrat.cinema.AppState
import com.adultaristocrat.cinema.ui.AA
import com.adultaristocrat.cinema.ui.AAButton
import com.adultaristocrat.cinema.ui.AATextField
import com.adultaristocrat.cinema.ui.Logo
import kotlinx.coroutines.delay

/** Экран блокировки: вход в приложение по паролю */
@Composable
fun LockScreen(state: AppState) {
    val lock = state.lock
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var wait by remember { mutableStateOf(0) }
    var forgot by remember { mutableStateOf(false) }

    LaunchedEffect(wait) {
        if (wait > 0) {
            delay(1000)
            wait--
        }
    }

    fun submit() {
        if (wait > 0 || password.isEmpty()) return
        if (lock.unlock(password)) {
            password = ""
            error = null
        } else {
            password = ""
            wait = lock.penaltySeconds
            error = "Неверный пароль"
        }
    }

    Box(Modifier.fillMaxSize().background(AA.Black), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 420.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Logo(140.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Lock, null, tint = AA.Red)
                Spacer(Modifier.padding(4.dp))
                Text("Введите пароль", color = AA.Text, style = MaterialTheme.typography.titleLarge)
            }
            AATextField(
                value = password,
                onValueChange = { password = it; error = null },
                singleLine = true,
                label = { Text("Пароль") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                colors = aaFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            error?.let {
                Text(
                    if (wait > 0) "$it. Повторите через $wait с" else it,
                    color = Color(0xFFFF6B6B), textAlign = TextAlign.Center,
                )
            }
            AAButton(if (wait > 0) "Подождите $wait с" else "Войти", Icons.Rounded.LockOpen, { submit() }, Modifier.fillMaxWidth())
            Text(
                "Забыли пароль?", color = AA.TextDim,
                modifier = Modifier.clickable { forgot = true }.padding(8.dp),
            )
        }
    }

    if (forgot) {
        Dialog(onDismissRequest = { forgot = false }) {
            Column(
                Modifier.widthIn(max = 460.dp).background(Color(0xF5080000), RoundedCornerShape(18.dp))
                    .border(1.dp, AA.Border, RoundedCornerShape(18.dp)).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("Сбросить пароль?", color = AA.Text, style = MaterialTheme.typography.titleLarge)
                Text(
                    "Пароль приложения будет удалён, а вход в аккаунт сброшен — нужно будет снова ввести " +
                        "логин и пароль от кинотеатра (или войти по коду). История и избранное сохранятся.",
                    color = AA.TextDim,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AAButton("Отмена", Icons.Rounded.Close, { forgot = false }, primary = false)
                    AAButton("Сбросить", Icons.Rounded.LockOpen, {
                        forgot = false
                        state.resetAppLock()
                    })
                }
            }
        }
    }
}

/** Настройки → «Пароль на вход» */
@Composable
fun AppLockSettings(state: AppState) {
    val lock = state.lock
    var dialog by remember { mutableStateOf<String?>(null) } // set | change | remove
    if (!lock.enabled) {
        Text(
            "Приложение будет открываться только после ввода пароля. Пароль хранится только на этом устройстве.",
            color = AA.TextDim, style = MaterialTheme.typography.bodySmall,
        )
        AAButton("Установить пароль", Icons.Rounded.Lock, { dialog = "set" }, primary = false)
    } else {
        Text("Пароль установлен", color = AA.Green)
        LockToggle(
            "Блокировать при сворачивании",
            "Пароль спросится снова, когда вернётесь в приложение",
            lock.lockOnBackground,
        ) { lock.updateLockOnBackground(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AAButton("Сменить пароль", Icons.Rounded.Lock, { dialog = "change" }, primary = false)
            AAButton("Убрать пароль", Icons.Rounded.LockOpen, { dialog = "remove" }, primary = false)
        }
    }
    dialog?.let { mode -> PasswordDialog(state, mode) { dialog = null } }
}

@Composable
private fun LockToggle(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val fv = com.adultaristocrat.cinema.ui.rememberFocusVisual()
    Row(
        Modifier.fillMaxWidth().background(if (fv.active) AA.Selector else Color(0xE0101010), RoundedCornerShape(10.dp))
            .border(if (fv.active) 2.dp else 1.dp, if (fv.active) AA.Red else AA.BorderDark, RoundedCornerShape(10.dp))
            .clickable(interactionSource = fv.interaction, indication = null) { onChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = AA.Text, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, color = AA.TextDim, style = MaterialTheme.typography.bodySmall)
        }
        androidx.compose.material3.Switch(
            checked = checked, onCheckedChange = null,
            colors = androidx.compose.material3.SwitchDefaults.colors(
                checkedThumbColor = AA.Text, checkedTrackColor = AA.Red,
                uncheckedThumbColor = AA.TextDim, uncheckedTrackColor = AA.SurfaceHigher,
            ),
        )
    }
}

@Composable
private fun PasswordDialog(state: AppState, mode: String, onClose: () -> Unit) {
    val lock = state.lock
    var old by remember { mutableStateOf("") }
    var p1 by remember { mutableStateOf("") }
    var p2 by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    fun save() {
        if (mode != "set" && !lock.check(old)) {
            error = "Текущий пароль неверный"
            return
        }
        if (mode == "remove") {
            lock.removePassword()
            state.showToast("Пароль убран")
            onClose()
            return
        }
        when {
            p1.length < 4 -> error = "Пароль — не меньше 4 символов"
            p1 != p2 -> error = "Пароли не совпадают"
            else -> {
                lock.setPassword(p1)
                state.showToast(if (mode == "set") "Пароль установлен" else "Пароль изменён")
                onClose()
            }
        }
    }

    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.widthIn(max = 460.dp).background(Color(0xF5080000), RoundedCornerShape(18.dp))
                .border(1.dp, AA.Border, RoundedCornerShape(18.dp)).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                when (mode) { "set" -> "Пароль на вход"; "change" -> "Сменить пароль"; else -> "Убрать пароль" },
                color = AA.Text, style = MaterialTheme.typography.titleLarge,
            )
            if (mode != "set") PwField(old, "Текущий пароль") { old = it; error = null }
            if (mode != "remove") {
                PwField(p1, "Новый пароль") { p1 = it; error = null }
                PwField(p2, "Повторите пароль") { p2 = it; error = null }
            }
            error?.let { Text(it, color = Color(0xFFFF6B6B)) }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AAButton("Отмена", Icons.Rounded.Close, onClose, primary = false)
                AAButton(if (mode == "remove") "Убрать" else "Сохранить", Icons.Rounded.Lock, { save() })
            }
        }
    }
}

@Composable
private fun PwField(value: String, label: String, onChange: (String) -> Unit) {
    AATextField(
        value = value, onValueChange = onChange, singleLine = true,
        label = { Text(label) },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
        colors = aaFieldColors(), modifier = Modifier.fillMaxWidth(),
    )
}
