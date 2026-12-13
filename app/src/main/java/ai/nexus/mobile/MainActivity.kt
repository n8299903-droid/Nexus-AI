package ai.nexus.mobile

import android.app.Activity
import android.app.DatePickerDialog
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.content.Context
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.text.Html
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.SocketTimeoutException
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.ExistingWorkPolicy
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Night = Color(0xFF0A101B)
private val Panel = Color(0xFF151E2D)
private val Violet = Color(0xFF8EA7FF)
private val Muted = Color(0xFFA8B3C5)
private val White = Color(0xFFF3F6FC)

class MainActivity : ComponentActivity() {
    private var currentShareIntent by mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        currentShareIntent = intent
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7001)
        setContent { NexusApp(this, currentShareIntent) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        currentShareIntent = intent
    }
}

class TaskReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val taskId = inputData.getLong("task_id", 0L)
        val title = inputData.getString("task_title") ?: "Задача"
        val channel = "nexus_task_reminders"
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(android.app.NotificationChannel(channel, "Напоминания о задачах", android.app.NotificationManager.IMPORTANCE_HIGH))
        val notification = NotificationCompat.Builder(applicationContext, channel)
            .setSmallIcon(R.drawable.ic_nexus).setContentTitle("Через 10 минут задача")
            .setContentText("Подготовься: $title").setStyle(NotificationCompat.BigTextStyle().bigText("Через 10 минут начнётся задача. Подготовься: $title"))
            .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).build()
        return try { NotificationManagerCompat.from(applicationContext).notify((taskId % Int.MAX_VALUE).toInt(), notification); Result.success() } catch (_: SecurityException) { Result.success() }
    }
}

private data class ChatMessage(val text: String, val fromUser: Boolean)
private data class ChatThread(val id: String, val title: String)
private data class NexusTask(val id: Long, val title: String, val due: String, val dueAt: Long, val done: Boolean)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NexusApp(context: Context, launchIntent: Intent? = null) {
    var apiKey by remember { mutableStateOf(SecureKeyStore.load(context)) }
    var showSettings by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var chatMode by remember { mutableStateOf("Обычный") }
    var showChatsDialog by remember { mutableStateOf(false) }
    var editingChatId by remember { mutableStateOf<String?>(null) }
    var chatNameDraft by remember { mutableStateOf("") }
    var processingStage by remember { mutableStateOf("") }
    val sharedText = remember(launchIntent) {
        if (launchIntent?.action == Intent.ACTION_SEND || launchIntent?.action == Intent.ACTION_SEND_MULTIPLE) {
            val plain = launchIntent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
            val clip = launchIntent.clipData?.let { data -> (0 until data.itemCount).mapNotNull { data.getItemAt(it).text?.toString() }.joinToString("\n") }.orEmpty()
            val html = launchIntent.getStringExtra(Intent.EXTRA_HTML_TEXT)?.let {
                if (Build.VERSION.SDK_INT >= 24) Html.fromHtml(it, Html.FROM_HTML_MODE_COMPACT).toString() else Html.fromHtml(it).toString()
            }.orEmpty()
            plain.ifBlank { clip }.ifBlank { html }.ifBlank { launchIntent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty() }.trim()
        } else ""
    }
    val sharedImages = remember(launchIntent) {
        buildList {
            if (launchIntent?.action == Intent.ACTION_SEND_MULTIPLE) {
                launchIntent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { addAll(it) }
            } else if (launchIntent?.action == Intent.ACTION_SEND) {
                launchIntent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let { add(it) }
            }
            launchIntent?.clipData?.let { clip -> for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { if (it !in this) add(it) } }
        }.distinct()
    }
    val attachedPhotos = remember { mutableStateListOf<Uri>() }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    var showAddTask by remember { mutableStateOf(false) }
    var scheduleText by remember { mutableStateOf(context.getSharedPreferences("nexus_schedule", Context.MODE_PRIVATE).getString("text", "") ?: "") }
    LaunchedEffect(launchIntent) {
        if (launchIntent?.action == Intent.ACTION_SEND || launchIntent?.action == Intent.ACTION_SEND_MULTIPLE) {
            if (sharedText.isNotBlank()) {
                scheduleText = sharedText
                saveSchedule(context, sharedText)
                tab = 2
            }
            if (sharedImages.isNotEmpty()) {
                attachedPhotos.clear()
                attachedPhotos.addAll(sharedImages.take(10))
                if (sharedText.isBlank()) tab = 1
            }
        }
    }
    val chatThreads = remember { mutableStateListOf<ChatThread>().apply { addAll(loadChatThreads(context)) } }
    var selectedChatId by remember { mutableStateOf(chatThreads.first().id) }
    val messages = remember { mutableStateListOf<ChatMessage>().apply { addAll(loadMessages(context, selectedChatId)) } }
    LaunchedEffect(selectedChatId) { messages.clear(); messages.addAll(loadMessages(context, selectedChatId)); error = null; draft = ""; attachedPhotos.clear() }
    val tasks = remember { mutableStateListOf<NexusTask>().apply { addAll(loadTasks(context)) } }
    LaunchedEffect(Unit) { tasks.filter { !it.done && it.dueAt > System.currentTimeMillis() }.forEach { scheduleTaskReminder(context, it) } }
    val scope = rememberCoroutineScope()
    LaunchedEffect(sharedText) {
        if (sharedText.isNotBlank()) saveSchedule(context, sharedText)
    }
    val listState = rememberLazyListState()

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val room = (10 - attachedPhotos.size).coerceAtLeast(0)
        uris.take(room).forEach { uri ->
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            attachedPhotos.add(uri)
        }
        if (uris.isNotEmpty()) {
            tab = 1
            error = if (uris.size > room) "Можно прикрепить максимум 10 фото." else null
        }
    }
    val schedulePhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            attachedPhotos.clear()
            uris.take(10).forEach { uri ->
                runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                attachedPhotos.add(uri)
            }
            draft = "РАСПОЗНАЙ РАСПИСАНИЕ С ФОТО И СРАЗУ ВЕРНИ ТОЛЬКО ГОТОВЫЙ РЕЗУЛЬТАТ НА РУССКОМ ЯЗЫКЕ. Нужна только колонка класса 7Инж (7 инженерный класс), не перечисляй и не анализируй другие классы. Если на фото несколько смен или таблиц, найди именно заголовок 7Инж и считывай уроки только из этой колонки. Сохраняй названия предметов дословно на русском, как они напечатаны на фото; не переводи их на английский и не переименовывай. Для каждого урока укажи номер урока, время начала и окончания, предмет и кабинет, если он указан. Сгруппируй по дням только если на фото действительно указано несколько дней; если дата одна, укажи эту дату. Если заголовок 7Инж или конкретная ячейка неразборчивы, напиши «неразборчиво» и не угадывай. Не показывай ход рассуждений, этапы анализа, английские заголовки, варианты догадок и пояснения о других классах. Форматируй кратким списком, пригодным для прямого сохранения в разделе «Расписание»."
            tab = 1
            error = if (uris.size > 10) "Для распознавания можно выбрать максимум 10 фото." else null
        }
    }

    val voiceInput = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!spoken.isNullOrBlank()) draft = listOf(draft, spoken).filter { it.isNotBlank() }.joinToString(" ")
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Violet, secondary = Color(0xFFC6B4FF), background = Night,
            surface = Panel, onBackground = White, onSurface = White
        )
    ) {
        Scaffold(
            containerColor = Night,
            topBar = {
                TopAppBar(
                    navigationIcon = { if (tab != 0) IconButton(onClick = { tab = 0 }) { Icon(Icons.Default.Home, contentDescription = "На главную", tint = White) } },
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(38.dp).background(
                                    Brush.linearGradient(listOf(Color(0xFF9DBBFF), Color(0xFF456DD8))),
                                    RoundedCornerShape(13.dp)
                                ),
                                contentAlignment = Alignment.Center
                            ) { Text("N", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Black) }
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("NEXUS AI", color = White, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp)
                                Text("ТВОЙ ИНТЕЛЛЕКТУАЛЬНЫЙ ЦЕНТР", color = Muted, fontSize = 8.sp, letterSpacing = 1.sp)
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { showSettings = true }) {
                            Icon(Icons.Default.Settings, contentDescription = "Настройки", tint = White)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Night)
                )
            },
            bottomBar = {
                NavigationBar(containerColor = Panel, contentColor = White) {
                    val navColors = NavigationBarItemDefaults.colors(selectedIconColor = Violet, selectedTextColor = Violet, indicatorColor = Color(0xFF30234C))
                    NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Default.Home, null) }, label = { Text("Главная") }, colors = navColors)
                    NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Default.SmartToy, null) }, label = { Text("Чат") }, colors = navColors)
                    NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Icon(Icons.Default.CalendarMonth, null) }, label = { Text("Расписание") }, colors = navColors)
                    NavigationBarItem(selected = tab == 3, onClick = { tab = 3 }, icon = { Icon(Icons.Default.Check, null) }, label = { Text("Задачи") }, colors = navColors)
                    NavigationBarItem(selected = tab == 4, onClick = { tab = 4 }, icon = { Icon(Icons.Default.Calculate, null) }, label = { Text("Калькулятор") }, colors = navColors)
                    NavigationBarItem(selected = tab == 5, onClick = { tab = 5 }, icon = { Icon(Icons.Default.Translate, null) }, label = { Text("Переводчик") }, colors = navColors)
                }
            }
        ) { padding ->
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    fadeIn(animationSpec = tween(130)) togetherWith
                        fadeOut(animationSpec = tween(90))
                },
                label = "Nexus screen transition"
            ) { page ->
            if (page == 0) {
                HomeScreen(
                    taskCount = tasks.count { !it.done },
                    onAssistant = { tab = 1 },
                    onSchedule = { tab = 2 },
                    onTasks = { tab = 3 },
                    onCalculator = { tab = 4 },
                    modifier = Modifier.fillMaxSize().padding(padding)
                )
            } else if (page == 1) {
                Column(
                    Modifier.fillMaxSize().padding(padding)
                        .background(Brush.verticalGradient(listOf(Color(0xFF16243A), Color(0xFF0D1522), Night)))
                        .padding(horizontal = 16.dp)
                ) {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(chatThreads.firstOrNull { it.id == selectedChatId }?.title ?: "Новый чат", color = White, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text("ТВОИ ДИАЛОГИ", color = Muted, fontSize = 9.sp, letterSpacing = 1.sp)
                        }
                        OutlinedButton(onClick = { showChatsDialog = true }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) { Text("Мои чаты", fontSize = 11.sp) }
                        IconButton(onClick = {
                            val thread = ChatThread(java.util.UUID.randomUUID().toString(), "Новый чат")
                            chatThreads.add(0, thread); saveChatThreads(context, chatThreads); selectedChatId = thread.id; chatMode = "Обычный"
                        }) { Icon(Icons.Default.Add, contentDescription = "Новый чат", tint = Violet) }
                    }
                    val chatModes = listOf("Обычный", "Объясни", "Реши задачу", "Контрольная")
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        chatModes.forEach { mode ->
                            FilterChip(
                                selected = chatMode == mode,
                                onClick = { chatMode = mode },
                                label = { Text(mode) }
                            )
                        }
                    }
                    if (chatMode != "Обычный") {
                        Text(
                            when (chatMode) {
                                "Объясни" -> "Режим объяснения включён. Напиши тему или прикрепи фото."
                                "Реши задачу" -> "Режим решения включён. Отправь условие задачи или фото."
                                else -> "Режим контрольной включён. Отправь вопрос или фото задания."
                            },
                            color = Violet,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(bottom = 5.dp)
                        )
                    }
                    if (messages.isEmpty()) {
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                            Spacer(Modifier.height(24.dp))
                            Surface(color = Panel, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(20.dp)) {
                                    Text("Твой AI-центр", color = White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                                    Text("Вопросы, фотографии, голос и планы на день в одном месте.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 7.dp))
                                }
                            }
                            Spacer(Modifier.height(18.dp))
                            SuggestionCard("✦  Объяснить сложную тему", "Разложу по полочкам простым языком") { draft = "Объясни простым языком: " }
                            SuggestionCard("▧  Проанализировать фото", "Прикрепи изображение и задай вопрос") { photoPicker.launch(arrayOf("image/*")) }
                            SuggestionCard("⌁  Составить план", "Разбей цель на понятные шаги") { draft = "Составь план: " }
                            Spacer(Modifier.height(12.dp))
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(vertical = 14.dp)
                        ) {
                            items(messages) { msg ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (msg.fromUser) Arrangement.End else Arrangement.Start) {
                                    Surface(color = if (msg.fromUser) Color(0xFF365B9D) else Panel, shape = RoundedCornerShape(18.dp), modifier = Modifier.widthIn(max = 330.dp)) {
                                        if (msg.fromUser) {
                                        Text(msg.text, Modifier.padding(14.dp), color = White, fontSize = 14.sp, lineHeight = 20.sp)
                                    } else {
                                        Column(Modifier.padding(14.dp)) {
                                            Text(
                                                msg.text,
                                                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                                                color = White,
                                                fontSize = 14.sp,
                                                lineHeight = 20.sp
                                            )
                                            TextButton(
                                                onClick = {
                                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                    clipboard.setPrimaryClip(ClipData.newPlainText("Nexus AI", msg.text))
                                                    Toast.makeText(context, "Ответ скопирован", Toast.LENGTH_SHORT).show()
                                                },
                                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                            ) {
                                                Text("Копировать ответ", color = Violet, fontSize = 11.sp)
                                            }
                                        }
                                    }
                                    }
                                }
                            }
                            if (loading) item {
                                Surface(color = Color(0xFF202B40), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Violet, strokeWidth = 2.dp)
                                            Text(processingStage.ifBlank { "Nexus обрабатывает запрос…" }, color = Violet, fontSize = 12.sp)
                                        }
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Violet, trackColor = Color(0xFF354158))
                                    }
                                }
                            }
                        }
                    }

                    error?.let { Text(it, color = Color(0xFFFF8B9A), fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp)) }
                    if (attachedPhotos.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
                            Text("Фото: ${attachedPhotos.size}/10", color = Color(0xFFC6B4FF), fontSize = 12.sp)
                            TextButton(onClick = { attachedPhotos.clear() }) { Text("Убрать все", color = Muted) }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 10.dp)
                            .background(Panel, RoundedCornerShape(24.dp)).padding(start = 4.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { photoPicker.launch(arrayOf("image/*")) }) {
                            Icon(Icons.Default.AddPhotoAlternate, contentDescription = "Прикрепить фото", tint = Violet)
                        }
                        OutlinedTextField(
                            value = draft, onValueChange = { draft = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("Напиши Nexus…", color = Muted, fontSize = 13.sp) },
                            maxLines = 4,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = White, unfocusedTextColor = White,
                                focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent,
                                cursorColor = Violet
                            )
                        )
                        IconButton(onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Говори, Nexus слушает")
                            }
                            runCatching { voiceInput.launch(intent) }.onFailure { error = "Голосовой ввод недоступен на этом устройстве." }
                        }) { Icon(Icons.Default.Mic, contentDescription = "Голосовой ввод", tint = Violet) }
                        IconButton(
                            modifier = Modifier.size(48.dp).background(if (!loading && (draft.isNotBlank() || attachedPhotos.isNotEmpty())) Violet else Color(0xFF343B4B), CircleShape),
                            enabled = !loading && (draft.isNotBlank() || attachedPhotos.isNotEmpty()),
                            onClick = {
                                val rawPrompt = draft.trim().ifBlank { "Проанализируй прикреплённые изображения подробно." }
                                val prompt = when (chatMode) {
                                    "Объясни" -> "Объясни простыми словами и по шагам: $rawPrompt"
                                    "Реши задачу" -> "Реши задачу пошагово, покажи ход решения и ответ: $rawPrompt"
                                    "Контрольная" -> "Режим контрольной. Дай точный и краткий ответ по заданию, без лишней воды; если нужно, добавь короткое обоснование. Задание: $rawPrompt"
                                    else -> rawPrompt
                                }
                                val photos = attachedPhotos.toList()
                                if (apiKey.isBlank()) { showSettings = true; error = "Сначала добавь API-ключ в настройках."; return@IconButton }
                                draft = ""
                                attachedPhotos.clear()
                                error = null
                                val userMessage = if (photos.isNotEmpty()) "📷 ${photos.size} фото · $prompt" else prompt
                                messages.add(ChatMessage(userMessage, true))
                                val activeIndex = chatThreads.indexOfFirst { it.id == selectedChatId }
                                if (activeIndex >= 0 && chatThreads[activeIndex].title == "Новый чат") {
                                    chatThreads[activeIndex] = chatThreads[activeIndex].copy(title = prompt.replace("\\n", " ").take(30))
                                    saveChatThreads(context, chatThreads)
                                }
                                saveMessages(context, selectedChatId, messages)
                                loading = true
                                processingStage = if (photos.isNotEmpty()) "Подготавливаю фотографии…" else "Отправляю запрос…"
                                scope.launch {
                                    try {
                                        val photoData = photos.map { uri -> async(Dispatchers.IO) { encodeImage(context, uri) } }.awaitAll()
                                        processingStage = if (photos.isNotEmpty()) "Отправляю ${photos.size} фото и запрос…" else "Получаю ответ от сервера…"
                                        // Для запросов с фото не передаём старые ответы ассистента: они могли быть на другом языке.
                                        val history = if (photos.isNotEmpty()) {
                                            messages.dropLast(1).filter { it.fromUser }.takeLast(4).toList()
                                        } else {
                                            messages.dropLast(1).takeLast(10).toList()
                                        }
                                        var answer = withContext(Dispatchers.IO) {
                                            askNexus(
                                                apiKey,
                                                history,
                                                prompt,
                                                photoData,
                                                if (photoData.isNotEmpty()) NEXUS_PHOTO_SYSTEM_PROMPT else NEXUS_SYSTEM_PROMPT
                                            )
                                        }
                                        // Если модель всё же выдала латиницу, запускаем обязательную проверку и исправление языка.
                                        if (photoData.isNotEmpty() && answer.any { it in 'A'..'Z' || it in 'a'..'z' }) {
                                            processingStage = "Проверяю язык и точность ответа…"
                                            answer = withContext(Dispatchers.IO) {
                                                rewritePhotoAnswerInRussian(apiKey, prompt, answer, photoData)
                                            }
                                        }
                                        messages.add(ChatMessage(answer, false))
                                        saveMessages(context, selectedChatId, messages)
                                    } catch (e: Exception) {
                                        error = if (e is SocketTimeoutException || e.cause is SocketTimeoutException) "Не удалось обработать запрос вовремя. Попробуй ещё раз."
                                        else e.message ?: "Не удалось получить ответ от сервера."
                                    } finally { loading = false; processingStage = "" }
                                }
                            }
                        ) { Icon(Icons.Default.Send, contentDescription = "Отправить", tint = White) }
                    }
                }
            } else if (page == 2) {
                ScheduleScreen(
                    value = scheduleText,
                    onValueChange = { scheduleText = it },
                    onSave = { saveSchedule(context, scheduleText) },
                    onPhotoImport = { schedulePhotoPicker.launch(arrayOf("image/*")) },
                    onAnalyze = {
                        val text = scheduleText.trim()
                        if (text.isNotBlank() && apiKey.isNotBlank()) {
                            tab = 1
                            val prompt = "Оформи это расписание на русском языке для сохранения в разделе «Расписание». Не переводи названия предметов и не меняй их написание. Если это табличное расписание для нескольких классов, используй только колонку 7Инж. Укажи время, предмет и кабинет, если он есть. Не добавляй ход рассуждений или английский текст. Неразборчивые данные так и пометь.\\n\\n$text"
                            draft = prompt
                        } else if (apiKey.isBlank()) { showSettings = true; error = "Сначала добавь API-ключ в настройках." }
                    },
                    modifier = Modifier.fillMaxSize().padding(padding)
                )
            } else if (page == 3) {
                TasksScreen(
                    tasks = tasks,
                    onAdd = { showAddTask = true },
                    onToggle = { task ->
                        val index = tasks.indexOfFirst { it.id == task.id }
                        if (index >= 0) {
                            val updated = task.copy(done = !task.done)
                            tasks[index] = updated
                            if (updated.done) WorkManager.getInstance(context).cancelUniqueWork("task_${task.id}") else scheduleTaskReminder(context, updated)
                        }
                        saveTasks(context, tasks)
                    },
                    onDelete = { task ->
                        tasks.removeAll { it.id == task.id }
                        WorkManager.getInstance(context).cancelUniqueWork("task_${task.id}")
                        saveTasks(context, tasks)
                    },
                    modifier = Modifier.fillMaxSize().padding(padding)
                )
            } else if (page == 4) {
                CalculatorScreen()
            } else {
                TranslatorScreen(apiKey = apiKey, onNeedKey = { showSettings = true }, modifier = Modifier.fillMaxSize().padding(padding))
            }
            }
        }

        if (showChatsDialog) {
            AlertDialog(onDismissRequest = { showChatsDialog = false }, containerColor = Panel,
                title = { Text("Мои чаты", color = White, fontWeight = FontWeight.Bold) },
                text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    chatThreads.forEach { thread ->
                        Row(Modifier.fillMaxWidth().background(if (thread.id == selectedChatId) Color(0xFF263754) else Color(0xFF1B2638), RoundedCornerShape(12.dp)).padding(start = 8.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { selectedChatId = thread.id; showChatsDialog = false }, modifier = Modifier.weight(1f)) { Text(thread.title, color = if (thread.id == selectedChatId) Violet else White, maxLines = 1) }
                            IconButton(onClick = { editingChatId = thread.id; chatNameDraft = thread.title }) { Icon(Icons.Default.Edit, contentDescription = "Переименовать", tint = Muted) }
                            IconButton(onClick = {
                                if (chatThreads.size > 1) {
                                    chatThreads.remove(thread); context.getSharedPreferences("nexus_chat_${thread.id}", Context.MODE_PRIVATE).edit().clear().apply()
                                    saveChatThreads(context, chatThreads); if (selectedChatId == thread.id) selectedChatId = chatThreads.first().id
                                } else { messages.clear(); saveMessages(context, selectedChatId, messages) }
                            }) { Icon(Icons.Default.Delete, contentDescription = "Удалить", tint = Color(0xFFFF8B9A)) }
                        }
                    }
                } },
                confirmButton = { TextButton(onClick = { showChatsDialog = false }) { Text("Закрыть", color = Violet) } },
                dismissButton = { TextButton(onClick = {
                    val thread = ChatThread(java.util.UUID.randomUUID().toString(), "Новый чат")
                    chatThreads.add(0, thread); saveChatThreads(context, chatThreads); selectedChatId = thread.id; showChatsDialog = false
                }) { Text("＋ Новый чат", color = Violet) } }
            )
        }
        if (editingChatId != null) {
            AlertDialog(onDismissRequest = { editingChatId = null }, containerColor = Panel,
                title = { Text("Название чата", color = White) },
                text = { OutlinedTextField(value = chatNameDraft, onValueChange = { chatNameDraft = it.take(40) }, singleLine = true, placeholder = { Text("Например, Математика") }) },
                confirmButton = { TextButton(onClick = {
                    val index = chatThreads.indexOfFirst { it.id == editingChatId }
                    if (index >= 0 && chatNameDraft.isNotBlank()) { chatThreads[index] = chatThreads[index].copy(title = chatNameDraft.trim()); saveChatThreads(context, chatThreads) }
                    editingChatId = null
                }) { Text("Сохранить", color = Violet) } },
                dismissButton = { TextButton(onClick = { editingChatId = null }) { Text("Отмена", color = Muted) } }
            )
        }
        if (showSettings) {
            var keyDraft by remember(apiKey) { mutableStateOf(apiKey) }
            AlertDialog(
                onDismissRequest = { showSettings = false },
                containerColor = Panel,
                title = { Text("Настройки Nexus", color = White, fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        Text("DeepSeek API-ключ", color = Muted, fontSize = 12.sp)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = keyDraft, onValueChange = { keyDraft = it },
                            singleLine = true, visualTransformation = PasswordVisualTransformation(),
                            placeholder = { Text("Вставь API-ключ") },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = White, unfocusedTextColor = White,
                                focusedBorderColor = Violet, unfocusedBorderColor = Color(0xFF514A60),
                                cursorColor = Violet
                            )
                        )
                        Text(
                            if (apiKey.isNotBlank()) "✓ Ключ уже сохранён на устройстве. После перезапуска вводить его не нужно."
                            else "После сохранения ключ будет зашифрован Android Keystore и останется на устройстве.",
                            color = if (apiKey.isNotBlank()) Color(0xFF9BE7B0) else Muted,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                        Spacer(Modifier.height(16.dp))
                        Text("Обновление приложения", color = White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("Проверить новую версию Nexus AI и скачать APK.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
                        OutlinedButton(
                            onClick = {
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/n8299903-droid/Nexus-AI/releases/latest"))) }
                                    .onFailure { error = "Не удалось открыть страницу обновления." }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Проверить обновления") }
                        Text("После скачивания подтверди установку на телефоне.", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val newKey = keyDraft.trim()
                            val saved = runCatching { SecureKeyStore.save(context, newKey) }.getOrDefault(false)
                            if (saved) {
                                apiKey = newKey
                                error = null
                                showSettings = false
                            } else {
                                error = "Не удалось сохранить API-ключ. Попробуй ещё раз."
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Violet)
                    ) { Text("Сохранить") }
                },
                dismissButton = { TextButton(onClick = { showSettings = false }) { Text("Закрыть", color = Muted) } }
            )
        }

        if (showAddTask) {
            var title by remember { mutableStateOf("") }
            var dueAt by remember { mutableLongStateOf(System.currentTimeMillis() + 3600000L) }
            var showClockPicker by remember { mutableStateOf(false) }
            val dueLabel = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale("ru")).format(java.util.Date(dueAt))
            AlertDialog(
                onDismissRequest = { showAddTask = false },
                containerColor = Panel,
                title = { Text("Новая задача", color = White) },
                text = {
                    Column {
                        OutlinedTextField(value = title, onValueChange = { title = it }, singleLine = true, label = { Text("Что нужно сделать?") })
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = {
                                val c = java.util.Calendar.getInstance().apply { timeInMillis = dueAt }
                                DatePickerDialog(context, { _, y, m, d -> dueAt = java.util.Calendar.getInstance().apply { timeInMillis = dueAt; set(y, m, d) }.timeInMillis }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).show()
                            }, modifier = Modifier.weight(1f)) { Text("Выбрать дату") }
                            OutlinedButton(onClick = { showClockPicker = true }, modifier = Modifier.weight(1f)) { Text("Выбрать время") }
                        }
                        Text(dueLabel, color = Violet, fontSize = 12.sp)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (title.isNotBlank()) {
                            val taskId = System.currentTimeMillis()
                            val newTask = NexusTask(taskId, title.trim(), dueLabel, dueAt, false)
                            tasks.add(newTask)
                            scheduleTaskReminder(context, newTask)
                            saveTasks(context, tasks)
                            showAddTask = false
                        }
                    }) { Text("Добавить", color = Violet) }
                },
                dismissButton = { TextButton(onClick = { showAddTask = false }) { Text("Отмена", color = Muted) } }
            )
            if (showClockPicker) {
                val clock = java.util.Calendar.getInstance().apply { timeInMillis = dueAt }
                val clockState = rememberTimePickerState(
                    initialHour = clock.get(java.util.Calendar.HOUR_OF_DAY),
                    initialMinute = clock.get(java.util.Calendar.MINUTE),
                    is24Hour = true
                )
                AlertDialog(
                    onDismissRequest = { showClockPicker = false },
                    containerColor = Panel,
                    title = { Text("Выбери время", color = White) },
                    text = { TimePicker(state = clockState) },
                    confirmButton = {
                        TextButton(onClick = {
                            dueAt = java.util.Calendar.getInstance().apply {
                                timeInMillis = dueAt
                                set(java.util.Calendar.HOUR_OF_DAY, clockState.hour)
                                set(java.util.Calendar.MINUTE, clockState.minute)
                                set(java.util.Calendar.SECOND, 0)
                            }.timeInMillis
                            showClockPicker = false
                        }) { Text("Готово", color = Violet) }
                    },
                    dismissButton = { TextButton(onClick = { showClockPicker = false }) { Text("Отмена", color = Muted) } }
                )
            }
        }
    }
}

@Composable
private fun TranslatorScreen(apiKey: String, onNeedKey: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var source by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Column(
        modifier.background(Brush.verticalGradient(listOf(Color(0xFF172A46), Night))).verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Переводчик", color = White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("Переводи русские слова и фразы на английский с произношением и обратным переводом.", color = Muted, fontSize = 13.sp)
        OutlinedTextField(
            value = source,
            onValueChange = { source = it; message = null },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
            placeholder = { Text("Напиши слово или фразу на русском…") },
            label = { Text("Текст для перевода") },
            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = White, unfocusedTextColor = White, focusedBorderColor = Violet, unfocusedBorderColor = Color(0xFF514A60), cursorColor = Violet)
        )
        Button(
            onClick = {
                if (apiKey.isBlank()) { onNeedKey(); message = "Сначала добавь API-ключ в настройках."; return@Button }
                if (source.isBlank()) { message = "Введи слово или фразу."; return@Button }
                busy = true
                message = null
                result = ""
                val textToTranslate = source.trim()
                scope.launch {
                    try {
                        result = withContext(Dispatchers.IO) {
                            askNexus(apiKey, emptyList(), textToTranslate, emptyList(), TRANSLATOR_SYSTEM_PROMPT)
                        }
                    } catch (e: Exception) {
                        message = e.message ?: "Не удалось выполнить перевод."
                    } finally { busy = false }
                }
            },
            enabled = !busy && source.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Violet)
        ) {
            if (busy) CircularProgressIndicator(modifier = Modifier.size(18.dp), color = White, strokeWidth = 2.dp)
            else Text("Перевести")
        }
        message?.let { Text(it, color = Color(0xFFFF9A9A), fontSize = 12.sp) }
        if (result.isNotBlank()) {
            Surface(color = Panel, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Результат перевода", color = Violet, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Text(result, color = White, fontSize = 15.sp, lineHeight = 22.sp)
                    TextButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Перевод", result))
                    }) { Text("Скопировать", color = Violet) }
                }
            }
        }
    }
}

@Composable
private fun HomeScreen(
    taskCount: Int,
    onAssistant: () -> Unit,
    onSchedule: () -> Unit,
    onTasks: () -> Unit,
    onCalculator: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier
            .background(Brush.verticalGradient(listOf(Color(0xFF172A46), Color(0xFF0D1728), Night)))
            .verticalScroll(rememberScrollState())
            .padding(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 18.dp)) {
            Box(
                Modifier.size(46.dp).background(
                    Brush.linearGradient(listOf(Color(0xFF9DBBFF), Color(0xFF456DD8))),
                    RoundedCornerShape(16.dp)
                ),
                contentAlignment = Alignment.Center
            ) {
                Text("N", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Black)
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("NEXUS AI", color = White, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text("ТВОЁ ПРОСТРАНСТВО", color = Muted, fontSize = 10.sp, letterSpacing = 1.2.sp)
            }
        }
        Text("Привет! Чем займёмся?", color = White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
        Text("Всё нужное для учёбы и планов на день.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 5.dp, bottom = 18.dp))

        Surface(
            onClick = onAssistant,
            shape = RoundedCornerShape(26.dp),
            color = Color.Transparent,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                Modifier.background(Brush.linearGradient(listOf(Color(0xFF315C9B), Color(0xFF253B68), Color(0xFF202C50))))
                    .padding(20.dp)
            ) {
                Text("✦  ТВОЙ AI-ПОМОЩНИК", color = Color(0xFFDCE7FF), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                Text("Есть вопрос?\nNexus на связи.", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp, modifier = Modifier.padding(top = 10.dp))
                Text("Чат, фотографии и голосовой ввод", color = Color(0xFFD0DAEF), fontSize = 12.sp, modifier = Modifier.padding(top = 7.dp))
                Text("ОТКРЫТЬ ЧАТ  →", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 17.dp))
            }
        }

        Text("МОИ РАЗДЕЛЫ", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, modifier = Modifier.padding(top = 22.dp, bottom = 10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            HomeActionCard("▦", "Расписание", "Уроки и занятия", onSchedule, Modifier.weight(1f))
            HomeActionCard("✓", "Задачи", "$taskCount активных", onTasks, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        HomeActionCard("⌗", "Калькулятор", "Быстрые вычисления", onCalculator, Modifier.fillMaxWidth())
        Spacer(Modifier.height(16.dp))
        Text("NEXUS AI  •  ТВОЙ УЧЕБНЫЙ ЦЕНТР", color = Color(0xFF71809A), fontSize = 9.sp, letterSpacing = 1.1.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable
private fun HomeActionCard(
    symbol: String,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = Color(0xFF17263B),
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(symbol, color = Color(0xFF9DBBFF), fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Text(title, color = White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 9.dp))
            Text(subtitle, color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun ScheduleScreen(value: String, onValueChange: (String) -> Unit, onSave: () -> Unit, onPhotoImport: () -> Unit, onAnalyze: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.background(Night).padding(18.dp)) {
        Text("Моё расписание", color = White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text("Вставь расписание или текст, которым поделились из MAX. Затем сохрани его или отправь Nexus на разбор.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 7.dp, bottom = 16.dp))
        OutlinedTextField(value = value, onValueChange = onValueChange, modifier = Modifier.fillMaxWidth().weight(1f), placeholder = { Text("Понедельник\\n08:30 Математика\\n09:20 Русский язык…") }, colors = OutlinedTextFieldDefaults.colors(focusedTextColor = White, unfocusedTextColor = White, focusedBorderColor = Violet, unfocusedBorderColor = Color(0xFF514A60), cursorColor = Violet))
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onPhotoImport, modifier = Modifier.fillMaxWidth()) { Text("Распознать расписание по фото") }
        Button(onClick = onSave, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF263B5A))) { Text("Сохранить расписание") }
        Button(onClick = onAnalyze, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), colors = ButtonDefaults.buttonColors(containerColor = Violet)) { Text("Проанализировать с AI") }
    }
}

@Composable
private fun CalculatorScreen() {
    var expression by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    val keys = listOf("7","8","9","÷","4","5","6","×","1","2","3","−","0",".","C","+")
    Column(Modifier.fillMaxSize().background(Night).verticalScroll(rememberScrollState()).padding(18.dp)) {
        Text("Калькулятор", color = White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("Простые вычисления без лишних разделов.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 5.dp, bottom = 18.dp))
        Surface(color = Panel, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("ВЫРАЖЕНИЕ", color = Muted, fontSize = 10.sp, letterSpacing = 1.2.sp)
                Text(expression.ifBlank { "0" }, color = White, fontSize = 30.sp, modifier = Modifier.fillMaxWidth().padding(top = 16.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                Text(result, color = Violet, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth().padding(top = 7.dp, bottom = 12.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                for (row in keys.chunked(4)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        row.forEach { key ->
                            FilledTonalButton(
                                onClick = {
                                    when (key) {
                                        "C" -> { expression = ""; result = "" }
                                        else -> expression += when (key) { "×" -> "*"; "÷" -> "/"; "−" -> "-"; else -> key }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(vertical = 14.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xFF293B56), contentColor = White)
                            ) { Text(key, fontSize = 19.sp) }
                        }
                    }
                }
                Button(
                    onClick = { result = runCatching { basicCalculate(expression) }.fold({ it.toString().removeSuffix(".0") }, { "Ошибка в выражении" }) },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Violet)
                ) { Text("Вычислить  =") }
            }
        }
    }
}

private fun basicCalculate(source: String): Double {
    val cleaned = source.replace(" ", "")
    val tokens = Regex("\\d+(?:\\.\\d+)?|[()+\\-*/]").findAll(cleaned).map { it.value }.toList()
    require(tokens.joinToString("") == cleaned && tokens.isNotEmpty())
    class Parser {
        var index = 0
        fun factor(): Double {
            if (tokens.getOrNull(index) == "-") { index++; return -factor() }
            if (tokens.getOrNull(index) == "(") {
                index++
                val value = expression()
                require(tokens.getOrNull(index) == ")")
                index++
                return value
            }
            return tokens.getOrNull(index++)?.toDoubleOrNull() ?: error("number")
        }
        fun term(): Double {
            var value = factor()
            while (tokens.getOrNull(index) == "*" || tokens.getOrNull(index) == "/") {
                val op = tokens[index++]
                val next = factor()
                value = if (op == "*") value * next else value / next
            }
            return value
        }
        fun expression(): Double {
            var value = term()
            while (tokens.getOrNull(index) == "+" || tokens.getOrNull(index) == "-") {
                val op = tokens[index++]
                val next = term()
                value = if (op == "+") value + next else value - next
            }
            return value
        }
    }
    val parser = Parser()
    val answer = parser.expression()
    require(parser.index == tokens.size)
    return answer
}

@Composable
private fun SuggestionCard(title: String, subtitle: String, onClick: () -> Unit) {
    Surface(onClick = onClick, color = Panel, shape = RoundedCornerShape(17.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(title, color = White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(subtitle, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
        }
    }
}

@Composable
private fun TasksScreen(
    tasks: List<NexusTask>,
    onAdd: () -> Unit,
    onToggle: (NexusTask) -> Unit,
    onDelete: (NexusTask) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.background(Night).padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Мои задачи", color = White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Text("${tasks.count { !it.done }} осталось выполнить", color = Muted, fontSize = 13.sp)
            }
            FilledIconButton(onClick = onAdd, colors = IconButtonDefaults.filledIconButtonColors(containerColor = Violet)) {
                Icon(Icons.Default.Add, contentDescription = "Добавить задачу", tint = Color.White)
            }
        }
        val completedCount = tasks.count { it.done }
        val totalCount = tasks.size
        val progress = if (totalCount == 0) 0f else completedCount.toFloat() / totalCount.toFloat()
        val overdueCount = tasks.count { !it.done && it.dueAt in 1 until System.currentTimeMillis() }
        Surface(color = Color(0xFF17263B), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
            Column(Modifier.padding(15.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Продуктивность", color = White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(if (totalCount == 0) "Добавь первую задачу и начни отслеживать прогресс" else "Выполнено $completedCount из $totalCount задач", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
                    }
                    Text("${(progress * 100).toInt()}%", color = Violet, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                Box(Modifier.fillMaxWidth().padding(top = 11.dp).height(7.dp).background(Color(0xFF34445D), RoundedCornerShape(8.dp))) {
                    if (progress > 0f) Box(Modifier.fillMaxWidth(progress).height(7.dp).background(Violet, RoundedCornerShape(8.dp)))
                }
                if (overdueCount > 0) {
                    Text("Просрочено задач: $overdueCount", color = Color(0xFFFF9A9A), fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
        if (tasks.isEmpty()) {
            Surface(color = Panel, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp)) {
                    Text("Пока задач нет", color = White, fontWeight = FontWeight.SemiBold)
                    Text("Добавь первую задачу, чтобы Nexus помогал держать планы под контролем.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                items(tasks, key = { it.id }) { task ->
                    Surface(color = Panel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = task.done, onCheckedChange = { onToggle(task) }, colors = CheckboxDefaults.colors(checkedColor = Violet, uncheckedColor = Muted))
                            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                                Text(task.title, color = if (task.done) Muted else White, fontWeight = FontWeight.Medium)
                                if (task.due.isNotBlank()) Text(task.due, color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
                                if (!task.done) Text(countdownLabel(task.dueAt), color = Violet, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
                            }
                            IconButton(onClick = { onDelete(task) }) { Icon(Icons.Default.Delete, contentDescription = "Удалить", tint = Muted) }
                        }
                    }
                }
            }
        }
    }
}

private const val NEXUS_SYSTEM_PROMPT = """Ты Nexus AI, русскоязычный помощник ученика 7 инженерного класса (7Инж). Всегда отвечай на русском языке. Не вставляй английские слова, заголовки, пояснения или дубли перевода, если пользователь прямо не просит об этом и если английский не является обязательной частью задания по английскому языку. Для заданий по русскому языку, математике, физике, информатике и другим предметам отвечай исключительно по-русски. Если пользователь прислал задание именно по английскому языку, выполни само упражнение на английском, а сразу после него дай полный перевод на русский. Не переключай язык из-за случайных английских слов, имён файлов или предыдущей переписки. Учитывай уровень 7 класса, следуй указанному способу решения, не выдумывай данные с фотографий, неразборчивое отмечай по-русски. Не показывай внутренние рассуждения."""
private const val NEXUS_PHOTO_SYSTEM_PROMPT = """Ты анализируешь фотографии для русскоязычного школьника. КРИТИЧЕСКОЕ ПРАВИЛО ЯЗЫКА: весь ответ, все заголовки, пояснения, шаги решения и комментарии пиши ТОЛЬКО НА РУССКОМ ЯЗЫКЕ. Не отвечай на английском только потому, что текст задания, учебник, интерфейс или надписи на фотографии написаны по-английски. Если на фото задание по русскому, математике, физике, химии, биологии, истории, географии или информатике, решение и объяснение должны быть полностью на русском. Если на фото именно упражнение по английскому языку, заполни требуемые английские ответы на английском, но после каждого ответа или блока сразу дай полный перевод и объяснение на русском. Сначала определи предмет и что именно требуется сделать. Не переводи само условие вместо решения. Не копируй английский текст задания целиком. Если часть фото неразборчива, честно укажи это по-русски и не угадывай. Уровень объяснения — 7 класс. Перед отправкой проверь: если это не задание по английскому языку, в ответе не должно быть английских предложений."""
private const val TRANSLATOR_SYSTEM_PROMPT = """Ты встроенный переводчик Nexus AI. Переводи русский текст на естественный английский. Для одного слова укажи основной перевод и 1-2 подходящих значения по контексту. Для фразы сохрани смысл и естественный порядок слов. Ответ строго на русском языке в таком формате: «Перевод:» затем английский вариант; «Произношение:» русская приблизительная запись произношения; «Обратный перевод:» перевод английского варианта на русский; «Пример:» короткое предложение на английском и его русский перевод. Не добавляй лишних вступлений и не меняй формат."""

private fun askNexus(apiKey: String, history: List<ChatMessage>, prompt: String, imageDataUrls: List<String>, systemInstruction: String = NEXUS_SYSTEM_PROMPT): String {
    val connection = (URL("https://api.aijuju.rest/v1/chat/completions").openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 10000
        readTimeout = 60000
        doOutput = true
        setRequestProperty("Authorization", "Bearer $apiKey")
        setRequestProperty("Content-Type", "application/json")
    }
    try {
        val chat = JSONArray()
        chat.put(JSONObject().put("role", "system").put("content", systemInstruction))
        history.forEach { chat.put(JSONObject().put("role", if (it.fromUser) "user" else "assistant").put("content", it.text)) }
        val userContent: Any = if (imageDataUrls.isEmpty()) prompt else JSONArray().apply {
            put(JSONObject().put("type", "text").put("text",
                "ОБЯЗАТЕЛЬНО: ответ дай на русском языке. Английский допускается только в самих ответах к упражнению по английскому языку, и тогда сразу добавь полный перевод на русский. Если предмет другой — ни одного английского предложения в ответе. Определи предмет по фото и выполни задание, а не просто перепиши или переведи условие.\n\nЗАПРОС: $prompt"))
            imageDataUrls.take(10).forEach { imageUrl ->
                put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", imageUrl).put("detail", "auto")))
            }
        }
        chat.put(JSONObject().put("role", "user").put("content", userContent))
        val body = JSONObject().put("model", "deepseek-v4.1-flash-1017").put("messages", chat).put("temperature", 0.2).put("max_tokens", 2200)
        connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val response = stream.bufferedReader().use { it.readText() }
        if (code !in 200..299) {
            throw IllegalStateException("Ошибка сервера (код $code). Проверь API-ключ и доступность модели.")
        }
        val root = JSONObject(response)
        val choices = root.optJSONArray("choices")
            ?: throw IllegalStateException("Сервер не вернул ответ. Попробуй повторить запрос.")
        if (choices.length() == 0) throw IllegalStateException("Модель вернула пустой список ответов.")
        val choice = choices.optJSONObject(0) ?: throw IllegalStateException("Сервер вернул некорректный ответ модели.")
        val message = choice.optJSONObject("message") ?: throw IllegalStateException("В ответе сервера отсутствует message.")
        val content = message.opt("content")
        val answer = when (content) {
            is String -> content.trim()
            is JSONArray -> (0 until content.length()).mapNotNull { index ->
                val part = content.optJSONObject(index)
                part?.optString("text")?.takeIf { it.isNotBlank() }
            }.joinToString("\n").trim()
            else -> ""
        }
        if (answer.isNotBlank() && answer != "null") {
            return answer
        }
        val reasoning = message.optString("reasoning_content").takeIf { it.isNotBlank() && it != "null" }
        if (reasoning != null) return reasoning
        throw IllegalStateException("Сервер вернул пустой ответ. Попробуй отправить запрос ещё раз или уменьшить количество фотографий.")
    } finally { connection.disconnect() }
}

private fun rewritePhotoAnswerInRussian(apiKey: String, originalPrompt: String, draftAnswer: String, imageDataUrls: List<String>): String {
    val connection = (URL("https://api.aijuju.rest/v1/chat/completions").openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 10000
        readTimeout = 60000
        doOutput = true
        setRequestProperty("Authorization", "Bearer $apiKey")
        setRequestProperty("Content-Type", "application/json")
    }
    try {
        val system = """Ты проверяешь и исправляешь готовый ответ Nexus AI перед показом школьнику. Сначала определи предмет по исходной фотографии и условию. Если это НЕ английский язык, перепиши ответ полностью на грамотном русском языке: все заголовки, объяснения, решения и выводы. Не оставляй английские предложения и случайные английские фразы. Сохрани правильное решение, числа, формулы и структуру задания; исправь ошибки и не добавляй выдуманных сведений. Если это именно упражнение по английскому языку, оставь необходимые ответы на английском, но сразу после каждого ответа дай полный перевод на русский. Верни только готовый ответ, без упоминания проверки и без вступления."""
        val content = JSONArray().apply {
            put(JSONObject().put("type", "text").put("text",
                "Исходное задание: $originalPrompt\n\nЧерновик ответа, который нужно проверить и при необходимости исправить:\n$draftAnswer"))
            imageDataUrls.take(10).forEach { imageUrl ->
                put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", imageUrl).put("detail", "auto")))
            }
        }
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", content))
        val body = JSONObject().put("model", "deepseek-v4.1-flash-1017")
            .put("messages", messages).put("temperature", 0.1).put("max_tokens", 2200)
        connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val response = stream.bufferedReader().use { it.readText() }
        if (code !in 200..299) throw IllegalStateException("Не удалось проверить язык ответа (код $code). Отправь фото ещё раз.")
        val choices = JSONObject(response).optJSONArray("choices")
            ?: throw IllegalStateException("Сервер не вернул исправленный ответ. Попробуй ещё раз.")
        val message = choices.optJSONObject(0)?.optJSONObject("message")
            ?: throw IllegalStateException("Сервер не вернул сообщение для проверки ответа.")
        // Разные совместимые API возвращают content либо строкой, либо массивом текстовых блоков.
        val rawContent = message.opt("content")
        val fixed = when (rawContent) {
            is String -> rawContent.trim()
            is JSONArray -> (0 until rawContent.length()).mapNotNull { index ->
                val part = rawContent.optJSONObject(index)
                part?.optString("text")?.takeIf { it.isNotBlank() && it != "null" }
            }.joinToString("\n").trim()
            else -> ""
        }
        if (fixed.isNotBlank() && fixed != "null") return fixed
        val reasoning = message.optString("reasoning_content").takeIf { it.isNotBlank() && it != "null" }
        if (reasoning != null) return reasoning
        throw IllegalStateException("Сервис проверки не вернул текст. Попробуй отправить фото ещё раз.")
    } finally {
        connection.disconnect()
    }
}

private fun encodeImage(context: Context, uri: Uri): String {
    val bitmap = if (Build.VERSION.SDK_INT >= 28) {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val width = info.size.width
            val height = info.size.height
            if (width <= 0 || height <= 0) throw IllegalArgumentException("Изображение пустое или повреждено.")
            val ratio = minOf(1f, 1024f / maxOf(width, height))
            decoder.setTargetSize((width * ratio).toInt().coerceAtLeast(1), (height * ratio).toInt().coerceAtLeast(1))
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE)
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            ?: throw IllegalStateException("Android не смог получить доступ к файлу изображения.")
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalArgumentException("Формат изображения не поддерживается или файл повреждён.")
        var sample = 1
        while (maxOf(bounds.outWidth / (sample * 2), bounds.outHeight / (sample * 2)) >= 1024) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.RGB_565 }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IllegalStateException("Не удалось повторно прочитать изображение из галереи.")
    }
    val output = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.JPEG, 65, output)
    bitmap.recycle()
    if (output.size() == 0) throw IllegalStateException("Не удалось подготовить изображение для отправки.")
    return "data:image/jpeg;base64," + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
}

private fun saveChatThreads(context: Context, threads: List<ChatThread>) {
    val array = JSONArray()
    threads.forEach { array.put(JSONObject().put("id", it.id).put("title", it.title)) }
    context.getSharedPreferences("nexus_chats", Context.MODE_PRIVATE).edit().putString("items", array.toString()).apply()
}
private fun loadChatThreads(context: Context): List<ChatThread> {
    val loaded = runCatching {
        val raw = context.getSharedPreferences("nexus_chats", Context.MODE_PRIVATE).getString("items", null) ?: return@runCatching emptyList()
        val array = JSONArray(raw)
        (0 until array.length()).map { i -> val item = array.getJSONObject(i); ChatThread(item.optString("id"), item.optString("title", "Новый чат")) }.filter { it.id.isNotBlank() }
    }.getOrDefault(emptyList())
    if (loaded.isNotEmpty()) return loaded
    val migrated = listOf(ChatThread("default", "Мой чат")); saveChatThreads(context, migrated); return migrated
}
private fun saveMessages(context: Context, chatId: String, messages: List<ChatMessage>) {
    val array = JSONArray()
    messages.takeLast(80).forEach { array.put(JSONObject().put("text", it.text).put("user", it.fromUser)) }
    context.getSharedPreferences("nexus_chat_$chatId", Context.MODE_PRIVATE).edit().putString("messages", array.toString()).apply()
}
private fun loadMessages(context: Context, chatId: String): List<ChatMessage> = runCatching {
    val prefs = context.getSharedPreferences("nexus_chat_$chatId", Context.MODE_PRIVATE)
    val raw = prefs.getString("messages", null) ?: (if (chatId == "default") context.getSharedPreferences("nexus_chat", Context.MODE_PRIVATE).getString("history", null) else null) ?: "[]"
    val array = JSONArray(raw)
    (0 until array.length()).map { i -> val item = array.getJSONObject(i); ChatMessage(item.optString("text"), item.optBoolean("user")) }
}.getOrDefault(emptyList())

private fun scheduleTaskReminder(context: Context, task: NexusTask) {
    val reminderAt = task.dueAt - TimeUnit.MINUTES.toMillis(10)
    val request = OneTimeWorkRequestBuilder<TaskReminderWorker>()
        .setInitialDelay((reminderAt - System.currentTimeMillis()).coerceAtLeast(0L), TimeUnit.MILLISECONDS)
        .setInputData(workDataOf("task_id" to task.id, "task_title" to task.title)).build()
    WorkManager.getInstance(context).enqueueUniqueWork("task_${task.id}", ExistingWorkPolicy.REPLACE, request)
}

private fun countdownLabel(dueAt: Long): String {
    val left = (dueAt - System.currentTimeMillis()).coerceAtLeast(0L) / 60000L
    val days = left / 1440
    val hours = (left % 1440) / 60
    val minutes = left % 60
    return if (dueAt <= System.currentTimeMillis()) "Срок наступил" else "Осталось: ${days}д ${hours}ч ${minutes}м"
}

private fun saveTasks(context: Context, tasks: List<NexusTask>) {
    val array = JSONArray()
    tasks.forEach { array.put(JSONObject().put("id", it.id).put("title", it.title).put("due", it.due).put("dueAt", it.dueAt).put("done", it.done)) }
    context.getSharedPreferences("nexus_tasks", Context.MODE_PRIVATE).edit().putString("items", array.toString()).apply()
    refreshNexusWidgets(context)
}

private fun saveSchedule(context: Context, text: String) {
    context.getSharedPreferences("nexus_schedule", Context.MODE_PRIVATE).edit().putString("text", text).apply()
    refreshNexusWidgets(context)
}

private fun loadTasks(context: Context): List<NexusTask> = runCatching {
    val raw = context.getSharedPreferences("nexus_tasks", Context.MODE_PRIVATE).getString("items", null) ?: "[]"
    val array = JSONArray(raw)
    (0 until array.length()).map { i ->
        val item = array.getJSONObject(i)
        NexusTask(item.optLong("id"), item.optString("title"), item.optString("due"), item.optLong("dueAt", System.currentTimeMillis()), item.optBoolean("done"))
    }
}.getOrDefault(emptyList())

private object SecureKeyStore {
    private const val PREFS = "nexus_secure"
    private const val VALUE = "api_key"
    private const val ALIAS = "nexus_api_key_v1"

    fun save(context: Context, value: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (value.isBlank()) {
            return prefs.edit().remove(VALUE).commit()
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return prefs.edit()
            .putString(VALUE, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .commit()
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
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}