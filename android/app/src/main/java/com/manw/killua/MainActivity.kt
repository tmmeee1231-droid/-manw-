package com.manw.killua

import android.os.Bundle
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.app.Activity
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch

private val Black = Color(0xFF080808)
private val Panel = Color(0xFF151515)
private val Red = Color(0xFFFF2638)
private val Muted = Color(0xFFAAAAAA)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        KilluaDiagnostics.installCrashHandler(this)
        KilluaDiagnostics.record(this, "APP_OPENED")
        setContent { KilluaApp() }
    }
}

@Composable
private fun KilluaApp() {
    var unlocked by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var attempts by remember { mutableIntStateOf(0) }
    var lockedUntil by remember { mutableLongStateOf(0L) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var skipNextStopLock by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                if (skipNextStopLock) {
                    skipNextStopLock = false
                } else {
                    unlocked = false
                    password = ""
                    error = ""
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Red, background = Black, surface = Panel)) {
        Surface(Modifier.fillMaxSize(), color = Black) {
            if (!unlocked) {
                LockScreen(
                    password = password,
                    onPasswordChange = { password = it; error = "" },
                    visible = visible,
                    onToggleVisible = { visible = !visible },
                    error = error,
                    onUnlock = {
                        val expected = BuildConfig.APP_GATE_PASSWORD
                        if (System.currentTimeMillis() < lockedUntil) {
                            error = "تم إيقاف المحاولات مؤقتًا. انتظر نصف دقيقة."
                        } else if (expected.isBlank()) {
                            error = "إعداد كلمة المرور غير مكتمل. اضبط KILLUA_APP_PASSWORD قبل البناء."
                        } else if (constantTimeEquals(password, expected)) {
                            unlocked = true
                            password = ""
                            attempts = 0
                            error = ""
                        } else {
                            attempts++
                            if (attempts >= 5) {
                                lockedUntil = System.currentTimeMillis() + 30_000L
                                attempts = 0
                                error = "محاولات كثيرة. انتظر نصف دقيقة."
                            } else {
                                error = "كلمة المرور غير صحيحة (" + (5 - attempts) + " محاولات متبقية)."
                            }
                        }
                    }
                )
            } else {
                DeviceClientScreen(
                    onLock = { unlocked = false; password = "" },
                    onOpenAccessibilitySettings = { skipNextStopLock = true }
                )
            }
        }
    }
}

private fun constantTimeEquals(a: String, b: String): Boolean {
    val aa = a.toByteArray(Charsets.UTF_8)
    val bb = b.toByteArray(Charsets.UTF_8)
    var diff = aa.size xor bb.size
    val max = maxOf(aa.size, bb.size)
    for (i in 0 until max) {
        val x = if (i < aa.size) aa[i].toInt() else 0
        val y = if (i < bb.size) bb[i].toInt() else 0
        diff = diff or (x xor y)
    }
    return diff == 0
}

@Composable
private fun LockScreen(
    password: String,
    onPasswordChange: (String) -> Unit,
    visible: Boolean,
    onToggleVisible: () -> Unit,
    error: String,
    onUnlock: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("🦅", fontSize = 62.sp)
        Text("كـيـلـوا", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black)
        Text("KILLUA CONTROL", color = Red, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
        Spacer(Modifier.height(34.dp))
        Card(colors = CardDefaults.cardColors(containerColor = Panel),
            shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = Red)
                    Spacer(Modifier.width(10.dp))
                    Text("أدخل كلمة المرور", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(18.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = onPasswordChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("كلمة المرور") },
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = onToggleVisible) {
                            Icon(if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "إظهار أو إخفاء كلمة المرور")
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Red, focusedLabelColor = Red, cursorColor = Red)
                )
                if (error.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(error, color = Red, fontSize = 12.sp)
                }
                Spacer(Modifier.height(18.dp))
                Button(onClick = onUnlock, enabled = password.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Red),
                    shape = RoundedCornerShape(12.dp)) {
                    Text("دخول", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Text("قفل دخول التطبيق فقط", color = Color.Gray, fontSize = 11.sp)
    }
}

@Composable
private fun DeviceClientScreen(
    onLock: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var paired by remember { mutableStateOf(PairingApi.isPaired(context)) }
    var message by remember { mutableStateOf("") }
    var messageIsError by remember { mutableStateOf(false) }
    var deviceStatus by remember { mutableStateOf("unknown") }
    var broadcasting by remember { mutableStateOf(false) }
    var pendingProjectionIntent by remember { mutableStateOf<Intent?>(null) }
    val projectionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val projectionData = result.data
        if (result.resultCode == Activity.RESULT_OK && projectionData != null) {
            val serviceIntent = Intent(context, ScreenBroadcastService::class.java)
                .putExtra(ScreenBroadcastService.EXTRA_RESULT_CODE, result.resultCode)
                .putExtra(ScreenBroadcastService.EXTRA_PROJECTION_DATA, projectionData)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(serviceIntent) else context.startService(serviceIntent)
            broadcasting = true
            message = "تم السماح بمشاركة الشاشة. افتح لوحة كيلوا لبدء جلسة البث."
            messageIsError = false
        } else {
            broadcasting = false
            message = "لم تتم الموافقة على مشاركة الشاشة."
            messageIsError = true
        }
    }
    var notificationsAllowed by remember {
        mutableStateOf(Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    }
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsAllowed = granted
        if (granted) {
            pendingProjectionIntent?.let { projectionLauncher.launch(it) }
        } else {
            pendingProjectionIntent = null
            message = "إذن الإشعارات مرفوض. لن يظهر إشعار البث في درج الإشعارات؛ يمكنك تفعيله من إعدادات التطبيق."
            messageIsError = true
        }
    }
    val notificationSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationsAllowed = granted
        message = if (granted) "تم تفعيل الإشعارات." else "لم يتم منح إذن الإشعارات."
        messageIsError = !granted
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && !notificationsAllowed) {
            notificationSettingsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(paired) {
        if (paired) {
            try { deviceStatus = PairingApi.checkStatus(context) }
            catch (e: Exception) { deviceStatus = "error"; message = e.message ?: "تعذر التحقق من حالة الربط"; messageIsError = true }
        }
    }

    BackHandler { onLock() }
    Scaffold(
        containerColor = Black,
        topBar = {
            Row(
                Modifier.fillMaxWidth().background(Panel).padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("كيلوا 🦅", color = Color.White, fontWeight = FontWeight.Black, fontSize = 22.sp)
                    Text("عميل الجهاز", color = Muted, fontSize = 11.sp)
                }
                TextButton(onClick = onLock) { Text("قفل", color = Red) }
            }
        }
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Text("هذا الهاتف", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Black)
                Text("اربط الهاتف بلوحة التحكم باستخدام رمز مؤقت ينشئه مالك اللوحة.", color = Muted, fontSize = 13.sp)
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("إذن الإشعارات", color = Color.White, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (notificationsAllowed) "الإشعارات مسموح بها على هذا الهاتف."
                            else "الإشعارات غير مفعّلة. فعّلها حتى يظهر إشعار واضح أثناء بث الشاشة.",
                            color = Muted, fontSize = 12.sp
                        )
                        if (Build.VERSION.SDK_INT >= 33 && !notificationsAllowed) {
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = { notificationSettingsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("طلب إذن الإشعارات") }
                        }
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp)) {
                        Text("حالة الجهاز", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (!paired) "غير مرتبط" else when (deviceStatus) {
                                "approved" -> "الجهاز معتمد من المالك"
                                "pending" -> "طلب الربط مُرسل — في انتظار موافقة المالك"
                                "revoked" -> "تم إلغاء ربط هذا الجهاز"
                                "error" -> "تعذر التحقق من حالة الجهاز"
                                else -> "جارٍ التحقق من حالة الجهاز..."
                            },
                            color = if (deviceStatus == "approved") Color(0xFF67D391) else if (paired) Color(0xFFFFC04D) else Red,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (paired) "بيانات الربط محفوظة بأمان. حالة الجهاز تتحدث من الخادم؛ الموافقة مطلوبة قبل أي ميزة مشاركة."
                            else "افتح لوحة كيلوا من جهاز المالك، وأنشئ رمز ربط صالحًا لمدة 5 دقائق، ثم أدخله هنا.",
                            color = Muted, fontSize = 12.sp, lineHeight = 19.sp
                        )
                        if (paired && deviceStatus == "approved") {
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    val manager = context.getSystemService(android.content.Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                    val captureIntent = manager.createScreenCaptureIntent()
                                    if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                        pendingProjectionIntent = captureIntent
                                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        projectionLauncher.launch(captureIntent)
                                    }
                                },
                                enabled = !busy && !broadcasting,
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Red)
                            ) { Text(if (broadcasting) "البث جاهز — افتح لوحة المالك" else "السماح ببث الشاشة") }
                            if (broadcasting) {
                                OutlinedButton(onClick = {
                                    context.stopService(Intent(context, ScreenBroadcastService::class.java))
                                    broadcasting = false
                                    message = "تم إيقاف بث الشاشة من هذا الهاتف."
                                }, modifier = Modifier.fillMaxWidth()) { Text("إيقاف البث من الهاتف") }
                            }
                            Text("سيظهر مربع موافقة أندرويد وإشعار دائم أثناء مشاركة الشاشة.", color = Muted, fontSize = 11.sp)
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = {
                                    onOpenAccessibilitySettings()
                                    context.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("إعداد إذن التحكم باللمس (اختياري)") }
                            Text("فعّل خدمة كيلوا يدويًا فقط إذا أردت إرسال اللمسات والسحب من لوحة المالك. يمكنك إيقافها من نفس الإعدادات.", color = Muted, fontSize = 11.sp, lineHeight = 17.sp)
                        }
                        if (paired) {
                            Spacer(Modifier.height(12.dp))
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        try { deviceStatus = PairingApi.checkStatus(context); message = "تم تحديث حالة الربط."; messageIsError = false }
                                        catch (e: Exception) { message = e.message ?: "تعذر التحقق"; messageIsError = true; deviceStatus = "error" }
                                        finally { busy = false }
                                    }
                                },
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (busy) "جارٍ التحقق..." else "تحديث حالة الربط") }
                            if (deviceStatus == "revoked" || deviceStatus == "error") {
                                TextButton(onClick = { PairingApi.clearPairing(context); paired = false; deviceStatus = "unknown"; message = "أدخل رمز ربط جديدًا من لوحة المالك." }) {
                                    Text("إعادة ربط هذا الهاتف", color = Red)
                                }
                            }
                        }
                        if (!paired) {
                            Spacer(Modifier.height(16.dp))
                            OutlinedTextField(
                                value = code,
                                onValueChange = { value -> code = value.filter { it.isDigit() }.take(8); message = "" },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("رمز الربط المكوّن من 8 أرقام") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Red, focusedLabelColor = Red, cursorColor = Red
                                )
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        message = ""
                                        messageIsError = false
                                        try {
                                            message = PairingApi.claim(context, code)
                                            paired = PairingApi.isPaired(context)
                                            code = ""
                                        } catch (e: Exception) {
                                            message = e.message ?: "تعذر إكمال طلب الربط"
                                            messageIsError = true
                                        } finally {
                                            busy = false
                                        }
                                    }
                                },
                                enabled = code.length == 8 && !busy,
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Red)
                            ) {
                                Text(if (busy) "جارٍ إرسال طلب الربط..." else "إرسال طلب الربط")
                            }
                        }
                        if (message.isNotBlank()) {
                            Spacer(Modifier.height(12.dp))
                            Text(message, color = if (messageIsError) Red else Color(0xFFFFC04D), fontSize = 12.sp, lineHeight = 18.sp)
                        }
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp)) {
                        Text("موافقة المالك مطلوبة", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Spacer(Modifier.height(7.dp))
                        Text(
                            "بعد إرسال الطلب، افتح لوحة كيلوا من جهاز المالك واضغط موافقة على الجهاز. إرسال الرمز وحده لا يمنح أي شخص صلاحية التحكم.",
                            color = Muted, fontSize = 12.sp, lineHeight = 19.sp
                        )
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp)) {
                        Text("الخصوصية والأمان", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Spacer(Modifier.height(7.dp))
                        Text(
                            "رمز الربط مؤقت ويُستخدم مرة واحدة. رمز الجهاز يُحفظ مشفرًا بمفتاح Android Keystore. مشاركة الشاشة لا تبدأ إلا بموافقة Android الظاهرة، والتحكم باللمس يتطلب تفعيل إمكانية الوصول يدويًا.",
                            color = Muted, fontSize = 12.sp, lineHeight = 19.sp
                        )
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp)) {
                        Text("تشخيص الأعطال", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Spacer(Modifier.height(7.dp))
                        Text(
                            "لو التطبيق وقف أو البث ظهر أسود، أنشئ تقريرًا يحتوي حالة الأذونات وآخر أحداث التطبيق وسبب آخر انهيار محفوظ.",
                            color = Muted, fontSize = 12.sp, lineHeight = 19.sp
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = {
                                KilluaDiagnostics.record(context, "REPORT_REQUESTED")
                                KilluaDiagnostics.shareReport(context)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Red)
                        ) { Text("إنشاء ومشاركة تقرير المشكلة") }
                        Text("سيظهر التقرير قبل إرساله، وأنت تختار التطبيق الذي تشاركه من خلاله.", color = Muted, fontSize = 11.sp)
                    }
                }
            }
            item {
                Text("KILLUA • ربط الجهاز بموافقة صاحبه فقط", color = Muted, fontSize = 11.sp)
            }
        }
    }
}
