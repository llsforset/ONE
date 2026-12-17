package com.lensen.one.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lensen.one.data.PinHash
import com.lensen.one.data.TokenStore
import com.lensen.one.data.enableRecentsProtection
import com.lensen.one.data.monotonicMillis
import com.lensen.one.ui.screens.SettingLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Clock

/**
 * 应用锁。两种密码：
 * - 解锁密码：进真实的界面。冷启动一定要输；退到后台超过 [LockEvents.LOCK_AFTER_MS] 再回来也要重输。
 *   开了指纹（并且这台设备能用）的话，指纹也能进真实界面
 * - 保护密码：进「阴阳」界面——界面一模一样，数据全是假的（见 DecoyBackend）
 * 两个密码都只存加盐哈希
 */
object AppLock {
    const val PIN_MIN = 4
    const val PIN_MAX = 8

    /** 现在是不是阴阳（假）界面 */
    var decoy by mutableStateOf(false)

    /** 不符合要求时的一句提示；合格返回 null */
    fun pinProblem(pin: String): String? = when {
        pin.length < PIN_MIN || pin.length > PIN_MAX -> "密码要是 $PIN_MIN–$PIN_MAX 位数字"
        !pin.all { it in '0'..'9' } -> "密码只能用数字"
        else -> null
    }

    enum class Unlock { REAL, DECOY, WRONG }

    /** 输入的密码是哪一个：恒定执行两轮完整哈希比对，消除是否设置保护密码及命中顺序的时间侧信道 */
    suspend fun check(store: TokenStore, pin: String): Unlock = withContext(Dispatchers.Default) {
        val realOk = PinHash.verify(store.readLockPin(), pin)
        val decoyOk = PinHash.verify(store.readDecoyPin(), pin)
        when {
            realOk -> Unlock.REAL
            decoyOk -> Unlock.DECOY
            else -> Unlock.WRONG
        }
    }

    /** 根据累计输错次数计算退避冷却时长（毫秒），防本机离线爆破 */
    fun lockoutMillis(failures: Int): Long = when {
        failures < 3 -> 0L
        failures <= 4 -> 3_000L
        failures == 5 -> 15_000L
        failures == 6 -> 30_000L
        failures == 7 -> 60_000L
        else -> MAX_LOCKOUT_MS
    }

    const val MAX_LOCKOUT_MS = 300_000L

    /** 这个密码是不是解锁密码 / 保护密码（设置保护密码时不许和解锁密码一样） */
    suspend fun isPin(store: TokenStore, pin: String, decoy: Boolean): Boolean = withContext(Dispatchers.Default) {
        PinHash.verify(if (decoy) store.readDecoyPin() else store.readLockPin(), pin)
    }

    suspend fun savePin(store: TokenStore, pin: String) {
        val hash = withContext(Dispatchers.Default) { PinHash.hash(pin) }
        store.writeLockPin(hash)
    }

    suspend fun saveDecoyPin(store: TokenStore, pin: String?) {
        val hash = pin?.let { withContext(Dispatchers.Default) { PinHash.hash(it) } }
        store.writeDecoyPin(hash)
    }
}

/**
 * 前后台和锁屏之间的关系（安卓 MainActivity 在 onStart / onStop 里调用）：
 * 退到后台时先盖一层遮罩——多任务列表里的缩略图不露出真实界面；回来的时候离开得不久就撤掉遮罩，
 * 离开太久就发一个信号让 App 把界面锁上
 */
object LockEvents {
    /** 退到后台超过这么久，回来时要重新解锁 */
    const val LOCK_AFTER_MS = 60_000L

    private var leftAt = 0L

    /** 界面上盖着一层遮罩：刚退到后台、或者锁屏开着 */
    val covered = MutableStateFlow(false)

    /** 当前是否处于锁屏状态（供 Camera、异步 AlertDialog 同步避让） */
    val locked = MutableStateFlow(false)

    /** 回到前台、离开得太久了：App 收到就把界面锁上（遮罩留着，锁屏在上面） */
    val relock = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** 系统的指纹验证框正开着：它会让页面走一次 onPause，那会儿不盖遮罩（见 MainActivity） */
    val biometricShowing = MutableStateFlow(false)

    fun left() {
        leftAt = monotonicMillis()
        covered.value = true
    }

    fun returned() {
        val left = leftAt
        leftAt = 0L
        val awayFor = if (left == 0L) 0L else monotonicMillis() - left
        if (left != 0L && awayFor >= LOCK_AFTER_MS) relock.tryEmit(Unit) else covered.value = false
    }

    /** 解锁之后撤掉遮罩 */
    fun uncover() {
        covered.value = false
    }
}

/** 解锁页：输对解锁密码进真实界面，输对保护密码进假界面；指纹只进真实界面；错误次数与冷却期持久化落盘 */
@Composable
fun LockScreen(store: TokenStore, onUnlocked: (AppLock.Unlock) -> Unit, onForgot: () -> Unit) {
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var confirmForgot by remember { mutableStateOf(false) }
    // 从本机持久化存储恢复失败次数与冷却期（杀进程无法绕过；单调时钟防运行期改系统时间绕过）
    var failures by remember { mutableIntStateOf(store.readLockFailures().coerceAtLeast(0)) }
    var lockUntilMono by remember {
        val nowEpoch = Clock.System.now().toEpochMilliseconds()
        val persistedRem = (store.readLockUntilEpochMs() - nowEpoch).coerceIn(0L, AppLock.MAX_LOCKOUT_MS)
        mutableStateOf(if (persistedRem > 0L) monotonicMillis() + persistedRem else 0L)
    }
    var remainingSec by remember { mutableIntStateOf(0) }
    var bioTick by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val currentOnUnlocked by rememberUpdatedState(onUnlocked)
    val canBio = store.readBioUnlock() && biometricAvailable()

    LaunchedEffect(lockUntilMono) {
        while (true) {
            val remMs = lockUntilMono - monotonicMillis()
            if (remMs <= 0L) {
                remainingSec = 0
                break
            }
            remainingSec = ((remMs + 999L) / 1000L).toInt()
            delay(250)
        }
    }

    // 锁着的时候按返回没反应
    BackHandler(enabled = true) {}

    fun clearBackoff() {
        failures = 0
        lockUntilMono = 0L
        remainingSec = 0
        store.writeLockFailures(0)
        store.writeLockUntilEpochMs(0L)
    }

    fun submit() {
        val pin = input.trim()
        if (checking || pin.isEmpty() || remainingSec > 0) return
        checking = true
        error = null
        scope.launch {
            delay((300L * failures.coerceAtMost(3)))
            when (val result = AppLock.check(store, pin)) {
                AppLock.Unlock.WRONG -> {
                    val next = failures + 1
                    failures = next
                    store.writeLockFailures(next)
                    val waitMs = AppLock.lockoutMillis(next)
                    if (waitMs > 0L) {
                        lockUntilMono = monotonicMillis() + waitMs
                        store.writeLockUntilEpochMs(Clock.System.now().toEpochMilliseconds() + waitMs)
                    }
                    input = ""
                    error = if (waitMs > 0L) "密码不正确，请稍后再试" else "密码不正确"
                    checking = false
                }
                else -> {
                    clearBackoff()
                    currentOnUnlocked(result)
                }
            }
        }
    }

    // 开了指纹的：锁屏一出来就先弹指纹，不用再点一下
    LaunchedEffect(Unit) {
        if (canBio) {
            delay(350)
            bioTick++
        }
    }
    BiometricUnlock(
        trigger = bioTick.takeIf { it > 0 },
        title = "解锁 ONE",
        onSuccess = {
            clearBackoff()
            currentOnUnlocked(AppLock.Unlock.REAL)
        },
        onFail = { },
    )

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 32.dp)
                .padding(top = 96.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                Icons.Outlined.Lock,
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(16.dp))
            Text("ONE", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("请输入解锁密码", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
            // 核对期间输入框不置灰：置灰会丢焦点，键盘就收起来了，输错了还得再点一下
            PinField(
                value = input,
                onValueChange = { if (!checking) input = it },
                label = "解锁密码",
                isError = error != null || remainingSec > 0,
                enabled = true,
                onDone = { submit() },
                autoFocus = true,
            )
            val errText = if (remainingSec > 0) "尝试次数过多，请 ${remainingSec} 秒后再试" else error.orEmpty()
            Text(
                errText,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = { submit() },
                enabled = !checking && input.isNotEmpty() && remainingSec == 0,
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Text("解锁")
            }
            if (canBio) {
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = { if (!checking) bioTick++ }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Icon(Icons.Outlined.Fingerprint, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("指纹解锁")
                }
            }
            Spacer(Modifier.height(40.dp))
            TextButton(onClick = { confirmForgot = true }) { Text("忘记密码？") }
        }
    }

    if (confirmForgot) {
        AlertDialog(
            onDismissRequest = { confirmForgot = false },
            title = { Text("忘记密码？") },
            text = { Text("将退出本机全部已登录账号并清除解锁密码，重新登录后需要重新设置。服务器上的数据不受影响。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmForgot = false
                    onForgot()
                }) { Text("退出并重置") }
            },
            dismissButton = { TextButton(onClick = { confirmForgot = false }) { Text("取消") } },
        )
    }
}

/**
 * 第一次打开（还没设过解锁密码）时必须走这一步，返回键关不掉：
 * ① 设解锁密码 → ② 保护密码、指纹都是选填的，可以跳过以后在「我 → 应用锁」里弄
 */
@Composable
fun LockSetup(store: TokenStore, onDone: () -> Unit) {
    // 若第 1 步已保存后因后台超时重锁，解锁后直接回到第 2 步，不重复要求设置解锁密码
    var step by remember { mutableIntStateOf(if (store.readLockPin() != null) 2 else 1) }
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var decoy by remember { mutableStateOf("") }
    var decoyConfirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var bioOn by remember { mutableStateOf(false) }
    var bioTick by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val canBio = biometricAvailable()

    BackHandler(enabled = true) {}

    BiometricUnlock(
        trigger = bioTick.takeIf { it > 0 },
        title = "开启指纹解锁",
        onSuccess = {
            bioOn = true
            store.writeBioUnlock(true)
        },
        onFail = { },
    )

    /** 第一步：解锁密码没填对返回 false，填对了存下来进第二步 */
    fun savePinAndNext() {
        val problem = AppLock.pinProblem(pin)
        when {
            problem != null -> error = problem
            pin != confirm -> error = "两次输入的不一样"
            else -> scope.launch {
                saving = true
                AppLock.savePin(store, pin)
                // 首次设置应用锁后立刻关闭系统最近任务缩略图，不必等重启生效
                enableRecentsProtection()
                saving = false
                error = null
                step = 2
            }
        }
    }

    /** 第二步：保护密码填了就存（没填等于跳过），然后进 App */
    fun saveDecoyAndFinish() {
        val problem = AppLock.pinProblem(decoy)
        when {
            problem != null -> error = problem
            decoy != decoyConfirm -> error = "两次输入的不一样"
            else -> scope.launch {
                saving = true
                // 保护密码不能和解锁密码相同：相同的话就只有真实界面了
                if (AppLock.isPin(store, decoy, decoy = false)) error = "保护密码不能和解锁密码相同"
                else {
                    if (decoy.isNotEmpty()) AppLock.saveDecoyPin(store, decoy)
                    onDone()
                }
                saving = false
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 32.dp)
                .padding(top = 72.dp, bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                Icons.Outlined.Lock,
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                if (step == 1) "设置解锁密码" else "保护密码（选填）",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                if (step == 1) {
                    "第一次使用，先设一个解锁密码。以后每次打开 ONE 都要用它解锁，4–8 位数字。"
                } else {
                    "在解锁页输入保护密码，进去的是一个全是假数据的界面，真实的数据都看不到。" +
                        "不想设可以先跳过，以后在「我 → 应用锁」里也能设。"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            if (step == 1) {
                PinField(value = pin, onValueChange = { pin = it }, label = "解锁密码", isError = error != null, enabled = !saving, onDone = { }, autoFocus = true)
                Spacer(Modifier.height(12.dp))
                PinField(value = confirm, onValueChange = { confirm = it }, label = "再输一次", isError = error != null, enabled = !saving, onDone = { savePinAndNext() })
                ErrorLine(error)
                Spacer(Modifier.height(24.dp))
                Button(onClick = { savePinAndNext() }, enabled = !saving, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text("下一步")
                }
            } else {
                PinField(value = decoy, onValueChange = { decoy = it }, label = "保护密码", isError = error != null, enabled = !saving, onDone = { })
                Spacer(Modifier.height(12.dp))
                PinField(value = decoyConfirm, onValueChange = { decoyConfirm = it }, label = "再输一次", isError = error != null, enabled = !saving, onDone = { saveDecoyAndFinish() })
                ErrorLine(error)
                if (canBio) {
                    Spacer(Modifier.height(20.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("指纹解锁", style = MaterialTheme.typography.bodyLarge)
                            Text("用指纹代替密码解锁；指纹只能进真实界面", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = bioOn,
                            onCheckedChange = { want ->
                                if (want) bioTick++ else {
                                    bioOn = false
                                    store.writeBioUnlock(false)
                                }
                            },
                        )
                    }
                }
                Spacer(Modifier.height(28.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(onClick = onDone, enabled = !saving, modifier = Modifier.weight(1f)) { Text("暂时跳过") }
                    Button(onClick = { saveDecoyAndFinish() }, enabled = !saving, modifier = Modifier.weight(1f).height(48.dp)) { Text("保存") }
                }
            }
        }
    }
}

/**
 * 「我 → 应用锁」这个页面。真实界面里能改解锁密码、开关指纹、设保护密码；
 * 假界面里只看得到「修改密码」（改的是保护密码），看不出还有另一套
 */
@Composable
fun AppLockSettings(store: TokenStore, decoy: Boolean, showMessage: (String) -> Unit) {
    var changePin by remember { mutableStateOf(false) }
    var changeDecoy by remember { mutableStateOf(false) }
    var bioOn by remember { mutableStateOf(store.readBioUnlock()) }
    var bioTick by remember { mutableIntStateOf(0) }
    val hasDecoy = store.readDecoyPin() != null
    val canBio = biometricAvailable()

    // 打开指纹之前先验证一次，免得是别人拿着已经解锁的手机顺手打开
    BiometricUnlock(
        trigger = bioTick.takeIf { it > 0 },
        title = "开启指纹解锁",
        onSuccess = {
            bioOn = true
            store.writeBioUnlock(true)
        },
        onFail = { },
    )

    Column(Modifier.padding(vertical = 8.dp)) {
        SettingLine(
            title = "解锁密码",
            text = if (decoy) "打开 ONE 时需要输入解锁密码" else "打开 ONE 时需要输入解锁密码；可以另外设一个保护密码",
        ) {
            TextButton(onClick = { changePin = true }) { Text("修改密码") }
        }
        if (!decoy) {
            if (canBio) {
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                SettingLine(title = "指纹解锁", text = "用指纹代替密码解锁") {
                    Switch(
                        checked = bioOn,
                        onCheckedChange = { want ->
                            if (want) bioTick++ else {
                                bioOn = false
                                store.writeBioUnlock(false)
                            }
                        },
                    )
                }
            }
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            SettingLine(
                title = "保护密码",
                text = if (hasDecoy) "已设置 · 输入它进入的是假数据界面" else "还没设置",
            ) {
                TextButton(onClick = { changeDecoy = true }) { Text(if (hasDecoy) "修改" else "设置") }
            }
        }
    }

    if (changePin) {
        ChangePinDialog(
            title = "修改解锁密码",
            current = { AppLock.isPin(store, it, decoy) },
            // 假界面里绝不比对真实解锁密码，防止通过改密弹窗做 Oracle 爆破真实密码或探测是否存在双密码；
            // 真界面里才校验新密码不能与保护密码相同（且必须在验证完旧密码之后执行）
            reject = { candidate ->
                if (decoy) {
                    null
                } else if (AppLock.isPin(store, candidate, decoy = true)) {
                    "不能和保护密码相同"
                } else {
                    null
                }
            },
            onSave = { if (decoy) AppLock.saveDecoyPin(store, it) else AppLock.savePin(store, it) },
            onDismiss = { changePin = false },
        )
    }
    if (changeDecoy) {
        DecoyPinDialog(
            store = store,
            onDismiss = { changeDecoy = false },
            showMessage = showMessage,
        )
    }
}

/** 进程级改密/保护密码旧密码错误退避计数，避免关窗重开重置延迟 */
private object PinDialogBackoff {
    var failures = 0
    suspend fun waitIfNeeded() {
        if (failures > 0) delay((500L * failures).coerceAtMost(10_000L))
    }
    fun recordFailure() { failures = (failures + 1).coerceAtMost(20) }
    fun reset() { failures = 0 }
}

/**
 * 改密码的弹窗：先输当前密码，再输两遍新密码。
 * reject：新密码不许用的时候返回一句原因（用不了另一个密码相同的）；能用返回 null
 */
@Composable
private fun ChangePinDialog(
    title: String,
    current: suspend (String) -> Boolean,
    reject: suspend (String) -> String?,
    onSave: suspend (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var old by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun save() {
        if (saving || old.isEmpty()) return
        val problem = AppLock.pinProblem(pin)
        if (problem != null) {
            error = problem
            return
        }
        if (pin != confirm) {
            error = "两次输入的不一样"
            return
        }
        scope.launch {
            saving = true
            PinDialogBackoff.waitIfNeeded()
            // 先核对当前密码，再校验新密码限制，杜绝未授权的候选密码 Oracle
            if (!current(old)) {
                PinDialogBackoff.recordFailure()
                error = "当前密码不正确"
            } else {
                PinDialogBackoff.reset()
                val rejected = reject(pin)
                if (rejected != null) {
                    error = rejected
                } else {
                    onSave(pin)
                    onDismiss()
                }
            }
            saving = false
        }
    }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(title) },
        text = {
            Column {
                PinField(value = old, onValueChange = { old = it; error = null }, label = "当前密码", isError = error != null, enabled = !saving, onDone = { }, autoFocus = true)
                Spacer(Modifier.height(10.dp))
                PinField(value = pin, onValueChange = { pin = it; error = null }, label = "新密码（4–8 位数字）", isError = error != null, enabled = !saving, onDone = { }, autoFocus = false)
                Spacer(Modifier.height(10.dp))
                PinField(value = confirm, onValueChange = { confirm = it; error = null }, label = "再输一次新密码", isError = error != null, enabled = !saving, onDone = { save() }, autoFocus = false)
                ErrorLine(error)
            }
        },
        confirmButton = { TextButton(onClick = { save() }, enabled = !saving) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text("取消") } },
    )
}

/** 设 / 改 / 取消保护密码的弹窗：操作前必须先验证当前真实解锁密码，消除 Oracle 与未授权删改 */
@Composable
private fun DecoyPinDialog(store: TokenStore, onDismiss: () -> Unit, showMessage: (String) -> Unit) {
    var currentReal by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val hadOne = remember { store.readDecoyPin() != null }

    fun save() {
        if (saving) return
        if (currentReal.isEmpty()) {
            error = "请先输入当前解锁密码"
            return
        }
        val problem = AppLock.pinProblem(pin)
        when {
            problem != null -> error = problem
            pin != confirm -> error = "两次输入的不一样"
            else -> scope.launch {
                saving = true
                PinDialogBackoff.waitIfNeeded()
                if (!AppLock.isPin(store, currentReal, decoy = false)) {
                    PinDialogBackoff.recordFailure()
                    error = "当前解锁密码不正确"
                } else {
                    PinDialogBackoff.reset()
                    if (pin == currentReal) {
                        error = "保护密码不能和解锁密码相同"
                    } else {
                        AppLock.saveDecoyPin(store, pin)
                        showMessage("保护密码已保存")
                        onDismiss()
                    }
                }
                saving = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(if (hadOne) "修改保护密码" else "设置保护密码") },
        text = {
            Column {
                Text(
                    "在解锁页输入这组密码，进入的是一个全是假数据的界面，真实数据不受影响。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                PinField(value = currentReal, onValueChange = { currentReal = it; error = null }, label = "当前解锁密码", isError = error != null, enabled = !saving, onDone = { }, autoFocus = true)
                Spacer(Modifier.height(10.dp))
                PinField(value = pin, onValueChange = { pin = it; error = null }, label = "保护密码（4–8 位数字）", isError = error != null, enabled = !saving, onDone = { }, autoFocus = false)
                Spacer(Modifier.height(10.dp))
                PinField(value = confirm, onValueChange = { confirm = it; error = null }, label = "再输一次", isError = error != null, enabled = !saving, onDone = { save() }, autoFocus = false)
                ErrorLine(error)
            }
        },
        confirmButton = { TextButton(onClick = { save() }, enabled = !saving) { Text("保存") } },
        dismissButton = {
            if (hadOne) TextButton(enabled = !saving, onClick = {
                if (currentReal.isEmpty()) {
                    error = "取消前请先输入当前解锁密码"
                    return@TextButton
                }
                scope.launch {
                    saving = true
                    PinDialogBackoff.waitIfNeeded()
                    if (!AppLock.isPin(store, currentReal, decoy = false)) {
                        PinDialogBackoff.recordFailure()
                        error = "当前解锁密码不正确"
                        saving = false
                        return@launch
                    }
                    PinDialogBackoff.reset()
                    AppLock.saveDecoyPin(store, null)
                    showMessage("已取消保护密码")
                    onDismiss()
                }
            }) { Text("取消保护密码") } else TextButton(onClick = onDismiss, enabled = !saving) { Text("取消") }
        },
    )
}

@Composable
private fun ErrorLine(error: String?) {
    Text(
        error ?: "",
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(top = 4.dp),
    )
}

/** 解锁密码的输入框：只收数字、遮住、密码键盘（输入法不联想、不学习） */
@Composable
private fun PinField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    isError: Boolean,
    enabled: Boolean,
    onDone: () -> Unit,
    autoFocus: Boolean = false,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val requester = remember { FocusRequester() }
    LaunchedEffect(autoFocus) {
        if (autoFocus) {
            requester.requestFocus()
            delay(150)
            keyboard?.show()
        }
    }
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(it.filter { c -> c in '0'..'9' }.take(AppLock.PIN_MAX)) },
        label = { Text(label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
        singleLine = true,
        enabled = enabled,
        isError = isError,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.NumberPassword,
            autoCorrect = false,
            capitalization = KeyboardCapitalization.None,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = Modifier.fillMaxWidth().focusRequester(requester),
    )
}
