package com.manw.killua

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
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

private val Black = Color(0xFF080808)
private val Panel = Color(0xFF151515)
private val Red = Color(0xFFFF2638)
private val Muted = Color(0xFFAAAAAA)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                unlocked = false
                password = ""
                error = ""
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
                NativeDashboard(
                    selectedTab = selectedTab,
                    onTabChange = { selectedTab = it },
                    onLock = { unlocked = false; password = "" }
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
private fun NativeDashboard(
    selectedTab: Int,
    onTabChange: (Int) -> Unit,
    onLock: () -> Unit
) {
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
                    Text("مركز إدارة الأجهزة", color = Muted, fontSize = 11.sp)
                }
                TextButton(onClick = onLock) { Text("قفل", color = Red) }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Panel, contentColor = Color.White) {
                NavigationBarItem(
                    selected = selectedTab == 0, onClick = { onTabChange(0) },
                    icon = { Icon(Icons.Default.Devices, contentDescription = null) },
                    label = { Text("الأجهزة") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1, onClick = { onTabChange(1) },
                    icon = { Icon(Icons.Default.Link, contentDescription = null) },
                    label = { Text("ربط جهاز") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2, onClick = { onTabChange(2) },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("الإعدادات") }
                )
            }
        }
    ) { padding ->
        when (selectedTab) {
            0 -> DevicesPage(Modifier.padding(padding))
            1 -> PairingPage(Modifier.padding(padding))
            else -> SettingsPage(Modifier.padding(padding))
        }
    }
}

@Composable
private fun DevicesPage(modifier: Modifier = Modifier) {
    LazyColumn(modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text("لوحة كيلوا", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black)
            Text("إدارة الأجهزة التي وافق أصحابها على الربط.", color = Muted, fontSize = 13.sp)
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Devices, contentDescription = null, tint = Red)
                        Spacer(Modifier.width(10.dp))
                        Text("الأجهزة المرتبطة", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(18.dp))
                    Text("لا توجد أجهزة مرتبطة حتى الآن", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("بعد إعداد خادم الربط وموافقة صاحب الجهاز، ستظهر الأجهزة وحالة اتصالها هنا.", color = Muted, fontSize = 12.sp)
                }
            }
        }
        item {
            StatusCard(
                title = "خدمة الاتصال",
                detail = "لم يتم نشر خادم الربط بعد. لا يوجد اتصال عن بُعد نشط.",
                status = "بانتظار إعداد الخادم"
            )
        }
        item {
            Text("الخصوصية", color = Red, fontWeight = FontWeight.Bold)
            Text("لا تبدأ مشاركة الشاشة أو التحكم إلا بعد موافقة ظاهرة على الهاتف، مع إشعار مستمر وزر لإيقاف الجلسة.", color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun PairingPage(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("ربط جهاز جديد", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Black)
        Text("الربط يتم برمز مؤقت، ثم يوافق صاحب الجهاز من هاتفه قبل إضافته إلى قائمتك.", color = Muted, fontSize = 13.sp)
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Link, contentDescription = null, tint = Red, modifier = Modifier.size(38.dp))
                Spacer(Modifier.height(10.dp))
                Text("إنشاء رمز ربط", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("إنشاء الرمز غير متاح حاليًا لأن خادم الربط لم يُنشر بعد. لن نعرض رمزًا وهميًا لا يعمل.", color = Muted, fontSize = 12.sp)
                Spacer(Modifier.height(14.dp))
                Button(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Red)) {
                    Text("الخادم غير جاهز")
                }
            }
        }
        StatusCard(
            title = "خطوات الربط",
            detail = "١) إنشاء رمز من الخادم. ٢) إدخاله في التطبيق الموجود على الجهاز الآخر. ٣) موافقة صاحبه. ٤) ضبط كلمة مرور مستقلة لهذا الجهاز."
        )
    }
}

@Composable
private fun SettingsPage(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("الإعدادات", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Black)
        StatusCard(title = "حماية التطبيق", detail = "يطلب التطبيق كلمة المرور عند كل تشغيل وعند الرجوع إليه من الخلفية.")
        StatusCard(title = "حماية الأجهزة", detail = "لكل جهاز كلمة مرور مستقلة. لا تُعرض كلمات المرور في لوحة الموقع ولا تُخزّن كنص صريح.")
        StatusCard(title = "الجلسات", detail = "مشاركة الشاشة والتحكم تتطلب موافقة صريحة من الجهاز المستهدف، وإشعارًا ظاهرًا، وإمكانية الإيقاف.")
    }
}

@Composable
private fun StatusCard(title: String, detail: String, status: String? = null) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            if (status != null) {
                Spacer(Modifier.height(6.dp))
                Text(status, color = Red, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(7.dp))
            Text(detail, color = Muted, fontSize = 12.sp, lineHeight = 19.sp)
        }
    }
}
