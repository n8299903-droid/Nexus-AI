package ai.nexus.mobile

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Night = Color(0xFF0B0A12)
private val Panel = Color(0xFF171522)
private val Violet = Color(0xFF9B72FF)
private val Muted = Color(0xFFAAA5B8)
private val White = Color(0xFFF7F4FF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { NexusApp(this) }
    }
}

data class ChatMessage(val text: String, val fromUser: Boolean)

@Composable
private fun NexusApp(context: Context) {
    var apiKey by remember { mutableStateOf(SecureKeyStore.load(context)) }
    var showSettings by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val messages = remember { mutableStateListOf<ChatMessage>() }
    val scope = rememberCoroutineScope()

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Violet,
            background = Night,
            surface = Panel,
            onBackground = White,
            onSurface = White
        )
    ) {
        Column(
            modifier = Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color(0xFF171126), Night, Night))
            ).padding(horizontal = 18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 22.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(46.dp).background(
                        Brush.linearGradient(listOf(Color(0xFFB69AFF), Color(0xFF7040D8))),
                        RoundedCornerShape(15.dp)
                    ),
                    contentAlignment = Alignment.Center
                ) {
                    Text("N", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Black)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("NEXUS AI", color = White, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Text("ТВОЙ ИНТЕЛЛЕКТУАЛЬНЫЙ ЦЕНТР", color = Muted, fontSize = 9.sp, letterSpacing = 1.2.sp)
                }
                IconButton(onClick = { showSettings = true }) {
                    Icon(Icons.Default.Settings, contentDescription = "Настройки", tint = White)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(15.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(38.dp).background(Color(0xFF30234C), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.SmartToy, contentDescription = null, tint = Violet)
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Nexus готов к работе", color = White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(if (apiKey.isBlank()) "Добавь API-ключ в настройках" else "Подключение настроено", color = Muted, fontSize = 12.sp)
                }
            }

            if (messages.isEmpty()) {
                Spacer(Modifier.height(32.dp))
                Text("Чем займёмся?", color = White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text("Я помогу разобраться, спланировать и найти решение.", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 7.dp))
                Spacer(Modifier.height(22.dp))
                SuggestionCard("✦  Объяснить сложную тему", "Разложу по полочкам простым языком") { draft = "Объясни простым языком: " }
                SuggestionCard("⌁  Составить план", "Задачи, цели и порядок действий") { draft = "Составь план: " }
                SuggestionCard("▧  Проанализировать", "Текст, идея или проблема") { draft = "Проанализируй: " }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(vertical = 18.dp)
                ) {
                    items(messages) { msg ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = if (msg.fromUser) Arrangement.End else Arrangement.Start) {
                            Box(
                                Modifier.widthIn(max = 310.dp).background(
                                    if (msg.fromUser) Color(0xFF51358B) else Panel,
                                    RoundedCornerShape(18.dp)
                                ).padding(14.dp)
                            ) { Text(msg.text, color = White, fontSize = 14.sp, lineHeight = 20.sp) }
                        }
                    }
                    if (loading) item { Text("Nexus думает…", color = Violet, fontSize = 13.sp) }
                }
            }

            error?.let {
                Text(it, color = Color(0xFFFF8B9A), fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 18.dp)
                    .background(Panel, RoundedCornerShape(24.dp)).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                    textStyle = TextStyle(color = White, fontSize = 14.sp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    decorationBox = { inner ->
                        Box {
                            if (draft.isEmpty()) Text("Напиши сообщение…", color = Muted, fontSize = 14.sp)
                            inner()
                        }
                    }
                )
                IconButton(
                    enabled = draft.isNotBlank() && !loading,
                    onClick = {
                        val prompt = draft.trim()
                        draft = ""
                        error = null
                        messages.add(ChatMessage(prompt, true))
                        loading = true
                        scope.launch {
                            try {
                                if (apiKey.isBlank()) throw IllegalStateException("Сначала добавь API-ключ в настройках.")
                                val answer = withContext(Dispatchers.IO) { askNexus(apiKey, messages.filter { !it.fromUser || it.text != prompt }.takeLast(12), prompt) }
                                messages.add(ChatMessage(answer, false))
                            } catch (e: Exception) {
                                error = e.message ?: "Не удалось получить ответ."
                            } finally { loading = false }
                        }
                    },
                    modifier = Modifier.size(44.dp).background(Violet, CircleShape)
                ) {
                    Icon(Icons.Default.ArrowUpward, contentDescription = "Отправить", tint = Color.White)
                }
            }
        }

        if (showSettings) {
            AlertDialog(
                onDismissRequest = { showSettings = false },
                containerColor = Panel,
                title = { Text("Настройки Nexus", color = White, fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        Text("DeepSeek API-ключ", color = Muted, fontSize = 12.sp)
                        Spacer(Modifier.height(8.dp))
                        var keyDraft by remember { mutableStateOf(apiKey) }
                        OutlinedTextField(
                            value = keyDraft,
                            onValueChange = { keyDraft = it },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            placeholder = { Text("Вставь API-ключ") },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = White, unfocusedTextColor = White,
                                focusedBorderColor = Violet, unfocusedBorderColor = Color(0xFF514A60),
                                cursorColor = Violet
                            )
                        )
                        Text("Ключ хранится локально на устройстве.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = {
                                apiKey = keyDraft.trim()
                                SecureKeyStore.save(context, apiKey)
                                showSettings = false
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Violet),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Сохранить") }
                    }
                },
                confirmButton = {},
                dismissButton = { TextButton(onClick = { showSettings = false }) { Text("Закрыть", color = Muted) } }
            )
        }
    }
}

@Composable
private fun SuggestionCard(title: String, subtitle: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = Panel,
        shape = RoundedCornerShape(17.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, color = White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(subtitle, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
        }
    }
}

private fun askNexus(apiKey: String, history: List<ChatMessage>, prompt: String): String {
    val url = URL("https://api.aijuju.rest/v1/chat/completions")
    val connection = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 15000
        readTimeout = 45000
        doOutput = true
        setRequestProperty("Authorization", "Bearer $apiKey")
        setRequestProperty("Content-Type", "application/json")
    }
    try {
        val chat = JSONArray()
        history.forEach { chat.put(JSONObject().put("role", if (it.fromUser) "user" else "assistant").put("content", it.text)) }
        chat.put(JSONObject().put("role", "user").put("content", prompt))
        val body = JSONObject()
            .put("model", "deepseek-v4.1-flash-1017")
            .put("messages", chat)
            .put("temperature", 0.6)
        connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val response = stream.bufferedReader().use { it.readText() }
        if (code !in 200..299) {
            val detail = runCatching { JSONObject(response).optJSONObject("error")?.optString("message") }.getOrNull()
            throw IllegalStateException("Ошибка API HTTP $code: ${detail?.takeIf { it.isNotBlank() } ?: response.take(240)}")
        }
        val root = JSONObject(response)
        return root.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content").trim()
    } finally { connection.disconnect() }
}

private object SecureKeyStore {
    private const val PREFS = "nexus_secure"
    private const val VALUE = "api_key"
    private const val ALIAS = "nexus_api_key_v1"

    fun save(context: Context, value: String) {
        if (value.isBlank()) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(VALUE).apply()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(VALUE, Base64.encodeToString(encrypted, Base64.NO_WRAP)).apply()
    }

    fun load(context: Context): String {
        return try {
            val encoded = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(VALUE, null) ?: return ""
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            val iv = bytes.copyOfRange(0, 12)
            val payload = bytes.copyOfRange(12, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(payload), Charsets.UTF_8)
        } catch (_: Exception) { "" }
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
