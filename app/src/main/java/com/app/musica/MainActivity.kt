package com.app.musica

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

// Paleta SSD Music
private val BgDark = Color(0xFF09090E)
private val CardDark = Color(0xFF14141F)
private val CardHighlight = Color(0xFF221B3A)
private val BorderGlass = Color(0x18FFFFFF)
private val AccentPurple = Color(0xFF7C4DFF)
private val AccentCyan = Color(0xFF00E5FF)
private val OfflineGreen = Color(0xFF00E676)
private val LiveRed = Color(0xFFFF3D57)

private val HOME_GENRES = listOf(
    "Para Você", "Forró", "Sertanejo", "Gospel", "Pagode",
    "Funk", "Rock", "Pop", "MPB", "Eletrônica", "Rap/Trap", "Reggae"
)

class MainActivity : ComponentActivity() {
    private var controller: MediaController? = null

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.parseColor("#1A1133")
        window.navigationBarColor = android.graphics.Color.parseColor("#0E0E16")

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = AccentPurple,
                    secondary = AccentCyan,
                    background = BgDark,
                    surface = CardDark
                )
            ) {
                MusicAppScreen(
                    onBindController = { onReady ->
                        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
                        val future = MediaController.Builder(this, token).buildAsync()
                        future.addListener({
                            controller = future.get()
                            onReady(controller!!)
                        }, ContextCompat.getMainExecutor(this))
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        controller?.release()
        super.onDestroy()
    }
}

private enum class BottomTab(val label: String) {
    HOME("Novidades"),
    PODCASTS("Podcasts"),
    RADIOS("Rádios"),
    LIBRARY("Biblioteca")
}

private enum class HomeFilter(val label: String) {
    ALL("Tudo"),
    SIMILAR("Parecidas"),
    SONGS("Músicas"),
    ALBUMS("Álbuns"),
    ARTISTS("Bandas")
}

private enum class LibraryFilter(val label: String) {
    PLAYLISTS("Playlists"),
    RECENT_ALBUMS("Álbuns"),
    FAV_TRACKS("Favoritas"),
    FAV_ARTISTS("Artistas"),
    OFFLINE("Offline")
}

private fun formatDuration(seconds: Long): String {
    if (seconds <= 0) return "0:00"
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

private fun isBluetoothAudioConnected(context: Context): Boolean {
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    return audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { device ->
        device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && (
                device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                ))
    }
}

private fun openBluetoothSettings(context: Context) {
    val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
}

@Composable
private fun rememberFastFlingBehavior(multiplier: Float = 1.6f): FlingBehavior {
    val defaultFling = ScrollableDefaults.flingBehavior()
    return remember(defaultFling, multiplier) {
        object : FlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
                return with(defaultFling) {
                    performFling(initialVelocity * multiplier)
                }
            }
        }
    }
}

@Composable
private fun PrototypeSearchBar(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onSearch: () -> Unit,
    onClear: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xFF181826))
            .border(1.dp, BorderGlass, RoundedCornerShape(22.dp))
            .padding(start = 14.dp, end = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            if (value.isEmpty()) {
                Text(placeholder, color = Color(0xFF8A8A9E), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                cursorBrush = SolidColor(AccentCyan),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (value.isNotEmpty()) {
            IconButton(onClick = onClear, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Limpar", tint = Color.Gray, modifier = Modifier.size(16.dp))
            }
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(AccentPurple, Color(0xFF536DFE))))
                .clickable { onSearch() },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Search, contentDescription = "Buscar", tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun PillChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(
                if (selected) Brush.horizontalGradient(listOf(AccentPurple, Color(0xFF5E35B1)))
                else Brush.horizontalGradient(listOf(CardDark, CardDark))
            )
            .border(1.dp, if (selected) Color.Transparent else BorderGlass, RoundedCornerShape(20.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else Color(0xFFB0B0C3),
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AboutScreen(onBack: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF1A1133), BgDark, BgDark)))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White)
                }
                Spacer(Modifier.width(6.dp))
                Text("Sobre o SSD Music", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            }

            Spacer(Modifier.height(22.dp))

            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(listOf(AccentPurple, AccentCyan))),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.MusicNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(46.dp))
            }

            Spacer(Modifier.height(14.dp))
            Text("SSD Music", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Versão ${BuildConfig.VERSION_NAME}",
                color = AccentCyan,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(CardHighlight)
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            )

            Spacer(Modifier.height(24.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CardDark)
                    .border(1.dp, BorderGlass, RoundedCornerShape(18.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(CardHighlight),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Code, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Desenvolvedor", color = Color(0xFF9A9AB0), fontSize = 12.sp)
                        Text("Josimar Sousa", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }

                HorizontalDivider(color = BorderGlass)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(CardHighlight),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Business, contentDescription = null, tint = AccentPurple, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Empresa", color = Color(0xFF9A9AB0), fontSize = 12.sp)
                        Text("SSD Soluções", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CardDark)
                    .border(1.dp, BorderGlass, RoundedCornerShape(18.dp))
                    .padding(18.dp)
            ) {
                Text("Sobre o aplicativo", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Streaming de músicas, álbuns, videoclipes, podcasts, rádios ao vivo e modo offline desenvolvidos para entregar praticidade, economia de dados e reforço de áudio no dia a dia.",
                    color = Color(0xFFA0A0B8),
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            }

            Spacer(Modifier.height(26.dp))
            Text(
                text = "© 2026 SSD Soluções\nTodos os direitos reservados.",
                color = Color(0xFF6E6E85),
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun LoginScreen(
    initialError: String?,
    onLoginSuccess: (AuthSession) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var loginInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember(initialError) { mutableStateOf(initialError) }

    fun submitLogin() {
        if (isLoading) return
        scope.launch {
            isLoading = true
            errorMessage = null
            when (val res = AuthManager.login(context, loginInput, passwordInput)) {
                is AuthResult.Success -> onLoginSuccess(res.session)
                is AuthResult.Error -> errorMessage = res.message
            }
            isLoading = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF1A1133), BgDark, BgDark)))
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Brush.linearGradient(listOf(AccentPurple, AccentCyan))),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.MusicNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
            }

            Spacer(Modifier.height(16.dp))
            Text("SSD Music", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
            Text("Acesso exclusivo para assinantes", color = Color(0xFFA0A0B8), fontSize = 13.sp)

            Spacer(Modifier.height(28.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(CardDark)
                    .border(1.dp, BorderGlass, RoundedCornerShape(20.dp))
                    .padding(20.dp)
            ) {
                OutlinedTextField(
                    value = loginInput,
                    onValueChange = { loginInput = it },
                    label = { Text("Telefone (com DDD) ou Login") },
                    placeholder = { Text("Ex: 85999990000") },
                    leadingIcon = { Icon(Icons.Default.Person, contentDescription = null, tint = AccentCyan) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(14.dp))

                OutlinedTextField(
                    value = passwordInput,
                    onValueChange = { passwordInput = it },
                    label = { Text("Senha / Código de acesso") },
                    leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null, tint = AccentCyan) },
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Mostrar senha",
                                tint = Color.Gray
                            )
                        }
                    },
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submitLogin() }),
                    modifier = Modifier.fillMaxWidth()
                )

                if (!errorMessage.isNullOrBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = errorMessage!!,
                        color = Color(0xFFFF6B6B),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Spacer(Modifier.height(20.dp))

                Button(
                    onClick = { submitLogin() },
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentPurple)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = Color.White)
                    } else {
                        Text("Entrar", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Text(
                text = "Cada acesso é liberado para 1 aparelho.\nPrecisa liberar troca de celular ou renovar? Fale com o suporte.",
                color = Color(0xFF7A7A90),
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text("v${BuildConfig.VERSION_NAME}", color = Color(0xFF55556B), fontSize = 11.sp)
        }
    }
}

@Composable
private fun ProfileSetupScreen(
    initialProfile: UserProfile?,
    authSession: AuthSession?,
    isFirstRun: Boolean,
    onSave: (UserProfile) -> Unit,
    onSkipOrBack: () -> Unit,
    onOpenAbout: () -> Unit,
    onLogout: () -> Unit
) {
    var nameInput by remember(initialProfile, authSession) {
        mutableStateOf(initialProfile?.name?.ifBlank { authSession?.nome.orEmpty() } ?: authSession?.nome.orEmpty())
    }
    var chosenGenres by remember(initialProfile) { mutableStateOf(initialProfile?.genres?.toSet() ?: emptySet()) }
    var bandsInput by remember(initialProfile) { mutableStateOf(initialProfile?.bands?.joinToString(", ").orEmpty()) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF1A1133), BgDark, BgDark)))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Brush.linearGradient(listOf(AccentPurple, AccentCyan))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.MusicNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text("SSD Music", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                }
                TextButton(onClick = onSkipOrBack) {
                    Text(if (isFirstRun) "Pular" else "Voltar", color = AccentCyan, fontWeight = FontWeight.SemiBold)
                }
            }

            if (authSession != null) {
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CardDark)
                        .border(1.dp, BorderGlass, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Conta: ${authSession.login}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        val validade = if (authSession.vencimento.isNotBlank()) {
                            "Plano válido até ${AuthManager.formatDateBr(authSession.vencimento)}"
                        } else {
                            "Acesso ativo"
                        }
                        Text(validade, color = OfflineGreen, fontSize = 12.sp)
                    }
                    TextButton(onClick = onLogout) {
                        Icon(Icons.Default.Logout, contentDescription = null, tint = Color(0xFFFF6B6B), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Sair", color = Color(0xFFFF6B6B), fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Text(
                text = if (isFirstRun) "Monte seu perfil musical" else "Editar perfil musical",
                color = Color.White,
                fontSize = 25.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Escolha os estilos e bandas que você mais curte para o SSD Music já abrir com novidades, álbuns e bandas parecidas feitas para você.",
                color = Color(0xFFA0A0B8),
                fontSize = 14.sp
            )

            Spacer(Modifier.height(18.dp))
            OutlinedTextField(
                value = nameInput,
                onValueChange = { nameInput = it },
                label = { Text("Seu nome (opcional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(18.dp))
            Text("Quais estilos você gosta?", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.height(10.dp))

            HOME_GENRES.drop(1).chunked(3).forEach { rowGenres ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowGenres.forEach { g ->
                        val isSel = g in chosenGenres
                        PillChip(
                            label = g,
                            selected = isSel,
                            onClick = { chosenGenres = if (isSel) chosenGenres - g else chosenGenres + g },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(3 - rowGenres.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text("Bandas ou artistas favoritos", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = bandsInput,
                onValueChange = { bandsInput = it },
                placeholder = { Text("Ex: Henrique e Juliano, Aviões, Sepultura") },
                supportingText = { Text("Separe por vírgula se colocar mais de um.", color = Color.Gray) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(20.dp))
            Button(
                onClick = {
                    val bandsList = bandsInput.split(",").map { it.trim() }.filter { it.isNotBlank() }
                    onSave(UserProfile(nameInput.trim(), chosenGenres.toList(), bandsList))
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AccentPurple)
            ) {
                Text(
                    text = if (isFirstRun) "Começar a ouvir" else "Salvar preferências",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }

            if (!isFirstRun) {
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onOpenAbout,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Sobre o SSD Music", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicAppScreen(onBindController: ((MediaController) -> Unit) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fastFling = rememberFastFlingBehavior(1.6f)

    var player by remember { mutableStateOf<MediaController?>(null) }
    var bottomTab by remember { mutableStateOf(BottomTab.HOME) }
    var homeFilter by remember { mutableStateOf(HomeFilter.ALL) }
    var libraryFilter by remember { mutableStateOf(LibraryFilter.PLAYLISTS) }

    // Estado centralizado no PlaybackService (mantém sincronizado mesmo com tela bloqueada)
    val playbackState by PlaybackService.state.collectAsState()
    val queue = playbackState.queue
    val currentIndex = playbackState.currentIndex
    val currentTrack = playbackState.currentTrack
    val currentRadio = playbackState.currentRadio
    val isPlayingOffline = playbackState.isPlayingOffline
    val isVideoMode = playbackState.isVideoMode
    val isLoadingAudio = playbackState.isLoadingAudio
    val playbackSpeed = playbackState.playbackSpeed
    val boostPercent = playbackState.boostPercent

    // Controle de Acesso (Login)
    var authSession by remember { mutableStateOf<AuthSession?>(null) }
    var isCheckingAuth by remember { mutableStateOf(true) }
    var authError by remember { mutableStateOf<String?>(null) }

    // Perfil, Sobre & Estilos
    var userProfile by remember { mutableStateOf(LibraryManager.loadUserProfile(context)) }
    var skippedInitialProfile by remember { mutableStateOf(false) }
    var isEditingProfile by remember { mutableStateOf(false) }
    var showAboutScreen by remember { mutableStateOf(false) }
    var selectedGenre by remember { mutableStateOf("Para Você") }
    val showProfileScreen = (userProfile == null && !skippedInitialProfile) || isEditingProfile

    // Bluetooth
    var isBtConnected by remember { mutableStateOf(isBluetoothAudioConnected(context)) }

    // Novidades, Parecidas & Busca
    var query by remember { mutableStateOf("") }
    var activeSearchQuery by remember { mutableStateOf("") }
    var homeFeed by remember { mutableStateOf<HomeFeed?>(null) }
    var isLoadingHome by remember { mutableStateOf(false) }
    var isRefreshingSimilar by remember { mutableStateOf(false) }
    var lastSimilarSeed by remember { mutableStateOf<String?>(null) }
    var searchResults by remember { mutableStateOf(SearchResults()) }
    var isSearching by remember { mutableStateOf(false) }

    // Podcasts
    var podcastQuery by remember { mutableStateOf("") }
    var podcasts by remember { mutableStateOf<List<Track>>(emptyList()) }
    var isLoadingPodcasts by remember { mutableStateOf(false) }

    // Rádios
    var radioQuery by remember { mutableStateOf("") }
    var radios by remember { mutableStateOf<List<RadioStation>>(emptyList()) }
    var isLoadingRadios by remember { mutableStateOf(false) }

    // Biblioteca local
    var favTracks by remember { mutableStateOf(LibraryManager.loadFavoriteTracks(context)) }
    var favArtists by remember { mutableStateOf(LibraryManager.loadFavoriteArtists(context)) }
    var recentAlbums by remember { mutableStateOf(LibraryManager.loadRecentAlbums(context)) }
    var playlists by remember { mutableStateOf(LibraryManager.loadPlaylists(context)) }
    var downloads by remember { mutableStateOf(LibraryManager.loadDownloadedTracks(context)) }
    var downloadingUrls by remember { mutableStateOf<Set<String>>(emptySet()) }

    // Telas de detalhe
    var selectedAlbum by remember { mutableStateOf<Album?>(null) }
    var albumTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var isLoadingAlbum by remember { mutableStateOf(false) }

    var selectedArtist by remember { mutableStateOf<Artist?>(null) }
    var artistAlbums by remember { mutableStateOf<List<Album>>(emptyList()) }
    var artistTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var artistSimilarBands by remember { mutableStateOf<List<Artist>>(emptyList()) }
    var artistSimilarSongs by remember { mutableStateOf<List<Track>>(emptyList()) }
    var isLoadingArtist by remember { mutableStateOf(false) }

    var selectedPlaylist by remember { mutableStateOf<UserPlaylist?>(null) }

    // Diálogos de Playlist
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var trackToAddToPlaylist by remember { mutableStateOf<Track?>(null) }

    // Estados locais da UI do player
    var isPlaying by remember { mutableStateOf(false) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var showExpandedPlayer by remember { mutableStateOf(false) }
    var uiErrorMsg by remember { mutableStateOf<String?>(null) }
    val displayError = uiErrorMsg ?: playbackState.errorMsg

    // Auto-update com progresso
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var isDownloadingUpdate by remember { mutableStateOf(false) }
    var updateProgress by remember { mutableIntStateOf(0) }

    fun reloadHome(profile: UserProfile? = userProfile, genre: String = selectedGenre) {
        scope.launch {
            isLoadingHome = true
            val feed = YouTubeService.loadHomeFeed(
                profile = profile,
                selectedGenre = genre,
                favoriteArtists = favArtists,
                recentAlbums = recentAlbums
            )
            homeFeed = feed
            lastSimilarSeed = feed.similarSeedLabel
            isLoadingHome = false
        }
    }

    fun refreshSimilarOnly() {
        if (isRefreshingSimilar) return
        scope.launch {
            isRefreshingSimilar = true
            try {
                val seedPool = buildList {
                    userProfile?.bands?.forEach { add(it) }
                    favArtists.forEach { add(it.name) }
                    recentAlbums.forEach { add(it.artist) }
                }.map { it.trim() }.filter { it.length >= 2 }.distinctBy { it.lowercase() }

                val nextBand = if (selectedGenre == "Para Você" && seedPool.isNotEmpty()) {
                    val different = seedPool.filterNot { it.equals(lastSimilarSeed, ignoreCase = true) }
                    (if (different.isNotEmpty()) different else seedPool).shuffled().firstOrNull()
                } else null

                val nextGenre = if (selectedGenre != "Para Você") {
                    selectedGenre
                } else {
                    userProfile?.genres?.shuffled()?.firstOrNull()
                }

                val discovery = YouTubeService.discoverSimilar(
                    seedBand = nextBand,
                    seedGenre = nextGenre
                )
                lastSimilarSeed = discovery.seedLabel
                homeFeed = (homeFeed ?: HomeFeed()).copy(
                    similarBands = discovery.bands,
                    similarBandsTitle = discovery.title,
                    similarSeedLabel = discovery.seedLabel,
                    similarNewReleases = discovery.newReleases
                )
            } catch (e: Exception) {
                uiErrorMsg = "Erro ao renovar bandas parecidas: ${e.message}"
            }
            isRefreshingSimilar = false
        }
    }

    fun performLogout() {
        PlaybackService.pauseAndReset()
        AuthManager.logout(context)
        authSession = null
        authError = null
        isEditingProfile = false
        showAboutScreen = false
        showExpandedPlayer = false
        homeFeed = null
    }

    fun recordRecentAlbum(album: Album) {
        recentAlbums = LibraryManager.saveRecentAlbum(context, album)
    }

    // Sinal leve de presença (Online / Visto por último) a cada 60 segundos com ?print=silent
    LaunchedEffect(authSession?.login) {
        val activeLogin = authSession?.login ?: return@LaunchedEffect
        while (true) {
            AuthManager.sendHeartbeat(activeLogin)
            delay(60_000L)
        }
    }

    // Monitora Bluetooth a cada 3 segundos
    LaunchedEffect(Unit) {
        while (true) {
            isBtConnected = isBluetoothAudioConnected(context)
            delay(3000)
        }
    }

    LaunchedEffect(currentTrack?.url) {
        currentTrack?.let {
            if (it.duration > 0) durationMs = it.duration * 1000L
        }
    }

    LaunchedEffect(player, isPlaying, currentTrack, currentRadio) {
        while (true) {
            player?.let { p ->
                isPlaying = p.isPlaying
                if (currentRadio == null) {
                    currentPosMs = p.currentPosition.coerceAtLeast(0L)
                    if (p.duration > 0) durationMs = p.duration
                    if (currentTrack?.isPodcast == true && currentPosMs > 5000L) {
                        LibraryManager.savePodcastProgress(context, currentTrack.url, currentPosMs)
                    }
                }
            }
            delay(1000)
        }
    }

    LaunchedEffect(bottomTab, authSession) {
        if (authSession == null) return@LaunchedEffect
        if (bottomTab == BottomTab.PODCASTS && podcasts.isEmpty()) {
            isLoadingPodcasts = true
            podcasts = runCatching { YouTubeService.searchPodcasts("podcast Brasil completo") }.getOrDefault(emptyList())
            isLoadingPodcasts = false
        }
        if (bottomTab == BottomTab.RADIOS && radios.isEmpty()) {
            isLoadingRadios = true
            radios = RadioService.getTopBrazilRadios()
            isLoadingRadios = false
        }
    }

    fun toggleFavTrack(track: Track) {
        favTracks = if (favTracks.any { it.url == track.url }) favTracks.filterNot { it.url == track.url } else listOf(track) + favTracks
        LibraryManager.saveFavoriteTracks(context, favTracks)
    }

    fun toggleFavArtist(artist: Artist) {
        favArtists = if (favArtists.any { it.name.equals(artist.name, ignoreCase = true) }) {
            favArtists.filterNot { it.name.equals(artist.name, ignoreCase = true) }
        } else listOf(artist) + favArtists
        LibraryManager.saveFavoriteArtists(context, favArtists)
    }

    fun createPlaylist(name: String) {
        if (name.isBlank()) return
        playlists = listOf(UserPlaylist(UUID.randomUUID().toString(), name.trim(), emptyList())) + playlists
        LibraryManager.savePlaylists(context, playlists)
    }

    fun deletePlaylist(playlist: UserPlaylist) {
        playlists = playlists.filterNot { it.id == playlist.id }
        LibraryManager.savePlaylists(context, playlists)
        if (selectedPlaylist?.id == playlist.id) selectedPlaylist = null
    }

    fun addTrackToPlaylist(playlist: UserPlaylist, track: Track) {
        playlists = playlists.map { pl ->
            if (pl.id == playlist.id && pl.tracks.none { it.url == track.url }) pl.copy(tracks = pl.tracks + track) else pl
        }
        LibraryManager.savePlaylists(context, playlists)
        selectedPlaylist = playlists.find { it.id == selectedPlaylist?.id }
    }

    fun removeTrackFromPlaylist(playlist: UserPlaylist, track: Track) {
        playlists = playlists.map { pl ->
            if (pl.id == playlist.id) pl.copy(tracks = pl.tracks.filterNot { it.url == track.url }) else pl
        }
        LibraryManager.savePlaylists(context, playlists)
        selectedPlaylist = playlists.find { it.id == selectedPlaylist?.id }
    }

    fun triggerDownload(track: Track) {
        if (downloads.any { it.url == track.url }) {
            downloads = LibraryManager.deleteDownload(context, track)
            return
        }
        if (track.url in downloadingUrls) return
        scope.launch {
            downloadingUrls = downloadingUrls + track.url
            if (LibraryManager.downloadTrack(context, track)) {
                downloads = LibraryManager.loadDownloadedTracks(context)
            } else {
                uiErrorMsg = "Falha ao baixar: ${track.title}"
            }
            downloadingUrls = downloadingUrls - track.url
        }
    }

    fun playRadio(station: RadioStation) {
        uiErrorMsg = null
        PlaybackService.playRadio(station)
    }

    fun playFromQueue(newQueue: List<Track>, startIndex: Int, forceVideo: Boolean = false, resumePosMs: Long? = null) {
        if (newQueue.isEmpty() || startIndex !in newQueue.indices) return
        uiErrorMsg = null
        val track = newQueue[startIndex]
        val savedPodPos = if (track.isPodcast) LibraryManager.getPodcastProgress(context, track.url) else 0L
        currentPosMs = resumePosMs ?: savedPodPos
        durationMs = track.duration * 1000L
        PlaybackService.playQueue(newQueue, startIndex, forceVideo, resumePosMs)
    }

    fun playNext() {
        uiErrorMsg = null
        PlaybackService.playNext()
    }

    fun playPrevious() {
        uiErrorMsg = null
        PlaybackService.playPrevious()
    }

    fun openAlbum(album: Album) {
        selectedAlbum = album
        albumTracks = emptyList()
        scope.launch {
            isLoadingAlbum = true
            uiErrorMsg = null
            try { albumTracks = YouTubeService.getAlbumTracks(album.url) } catch (e: Exception) { uiErrorMsg = "Erro ao abrir álbum: ${e.message}" }
            isLoadingAlbum = false
        }
    }

    fun openArtist(artist: Artist) {
        selectedAlbum = null
        selectedPlaylist = null
        selectedArtist = artist
        artistAlbums = emptyList()
        artistTracks = emptyList()
        artistSimilarBands = emptyList()
        artistSimilarSongs = emptyList()
        scope.launch {
            isLoadingArtist = true
            uiErrorMsg = null
            try {
                val resDeferred = async { YouTubeService.searchAll(artist.name) }
                val simDeferred = async {
                    runCatching {
                        YouTubeService.discoverSimilar(
                            seedBand = artist.name,
                            seedGenre = null,
                            excludeNames = setOf(artist.name)
                        )
                    }.getOrDefault(SimilarDiscovery())
                }
                val res = resDeferred.await()
                val sim = simDeferred.await()
                artistAlbums = res.albums.take(10)
                artistTracks = res.songs.take(15)
                artistSimilarBands = sim.bands
                artistSimilarSongs = sim.newReleases
            } catch (e: Exception) {
                uiErrorMsg = "Erro ao carregar artista: ${e.message}"
            }
            isLoadingArtist = false
        }
    }

    fun runSearch(term: String) {
        if (term.isBlank()) { activeSearchQuery = ""; return }
        activeSearchQuery = term
        bottomTab = BottomTab.HOME
        scope.launch {
            isSearching = true
            uiErrorMsg = null
            try { searchResults = YouTubeService.searchAll(term) } catch (e: Exception) { uiErrorMsg = "Erro na busca: ${e.message}" }
            isSearching = false
        }
    }

    BackHandler(enabled = showAboutScreen || isEditingProfile || showExpandedPlayer || selectedAlbum != null || selectedArtist != null || selectedPlaylist != null) {
        when {
            showAboutScreen -> showAboutScreen = false
            isEditingProfile -> isEditingProfile = false
            showExpandedPlayer -> showExpandedPlayer = false
            selectedAlbum != null -> selectedAlbum = null
            selectedArtist != null -> selectedArtist = null
            selectedPlaylist != null -> selectedPlaylist = null
        }
    }

    LaunchedEffect(Unit) {
        onBindController { mediaController ->
            player = mediaController
            isPlaying = mediaController.isPlaying
            mediaController.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            })
        }
        launch { updateInfo = UpdateManager.checkForUpdate() }

        // Valida acesso salvo antes de liberar o app
        isCheckingAuth = true
        when (val res = AuthManager.verifyActiveSession(context)) {
            is AuthResult.Success -> {
                authSession = res.session
                if (userProfile != null) {
                    reloadHome(userProfile, selectedGenre)
                }
            }
            is AuthResult.Error -> {
                authSession = null
                authError = res.message.ifBlank { null }
            }
        }
        isCheckingAuth = false
    }

    // 1. Verificando acesso salvo
    if (isCheckingAuth) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF1A1133), BgDark, BgDark))),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Brush.linearGradient(listOf(AccentPurple, AccentCyan))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.MusicNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(34.dp))
                }
                Spacer(Modifier.height(16.dp))
                CircularProgressIndicator(color = AccentCyan, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
                Spacer(Modifier.height(10.dp))
                Text("Validando acesso...", color = Color(0xFFA0A0B8), fontSize = 13.sp)
            }
        }
        return
    }

    // 2. Tela de Login (antes do Perfil e das Músicas)
    if (authSession == null) {
        LoginScreen(
            initialError = authError,
            onLoginSuccess = { session ->
                authSession = session
                authError = null
                if (userProfile != null) {
                    reloadHome(userProfile, selectedGenre)
                }
            }
        )
        return
    }

    // 2.5 Tela Sobre o Aplicativo
    if (showAboutScreen) {
        AboutScreen(onBack = { showAboutScreen = false })
        return
    }

    // 3. Tela cheia de Perfil ANTES de mostrar as músicas
    if (showProfileScreen) {
        val isFirstRun = userProfile == null && !skippedInitialProfile
        ProfileSetupScreen(
            initialProfile = userProfile,
            authSession = authSession,
            isFirstRun = isFirstRun,
            onSave = { newProfile ->
                LibraryManager.saveUserProfile(context, newProfile)
                userProfile = newProfile
                skippedInitialProfile = true
                isEditingProfile = false
                selectedGenre = "Para Você"
                reloadHome(newProfile, "Para Você")
            },
            onSkipOrBack = {
                if (isFirstRun) {
                    skippedInitialProfile = true
                    reloadHome(null, "Para Você")
                } else {
                    isEditingProfile = false
                }
            },
            onOpenAbout = { showAboutScreen = true },
            onLogout = { performLogout() }
        )
        return
    }

    val isShowingSearch = activeSearchQuery.isNotBlank()
    val displayAlbums = if (isShowingSearch) searchResults.albums else homeFeed?.newAlbums.orEmpty()
    val forYouAlbums = homeFeed?.forYouAlbums.orEmpty()
    val musicMixes = homeFeed?.musicMixes.orEmpty()
    val similarBands = homeFeed?.similarBands.orEmpty()
    val similarNewReleases = homeFeed?.similarNewReleases.orEmpty()
    val displayArtists = if (isShowingSearch) searchResults.artists else homeFeed?.suggestedBands.orEmpty()
    val displaySongs = if (isShowingSearch) searchResults.songs else homeFeed?.trendingSongs.orEmpty()

    Scaffold(
        containerColor = BgDark,
        bottomBar = {
            Column(modifier = Modifier.background(BgDark)) {
                val hasActiveMedia = currentRadio != null || currentTrack != null
                if (hasActiveMedia) {
                    val title = currentRadio?.name ?: currentTrack!!.title
                    val subtitle = currentRadio?.let { "AO VIVO • ${it.state}" } ?: currentTrack!!.artist
                    val thumb = currentRadio?.favicon ?: currentTrack!!.thumbnailUrl
                    val progress = if (currentRadio == null && durationMs > 0) (currentPosMs.toFloat() / durationMs).coerceIn(0f, 1f) else 1f

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Brush.horizontalGradient(listOf(Color(0xFF231942), Color(0xFF161624))))
                            .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
                            .clickable { if (currentRadio == null) showExpandedPlayer = true }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = thumb,
                                contentDescription = null,
                                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(CardDark),
                                contentScale = ContentScale.Crop
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                    if (isPlayingOffline) {
                                        Spacer(Modifier.width(6.dp))
                                        Icon(Icons.Default.OfflinePin, contentDescription = "Offline", tint = OfflineGreen, modifier = Modifier.size(14.dp))
                                    }
                                    if (boostPercent > 0) {
                                        Spacer(Modifier.width(5.dp))
                                        Icon(Icons.Default.VolumeUp, contentDescription = "Volume Extra", tint = OfflineGreen, modifier = Modifier.size(14.dp))
                                    }
                                    if (isBtConnected) {
                                        Spacer(Modifier.width(5.dp))
                                        Icon(Icons.Default.BluetoothConnected, contentDescription = "Bluetooth", tint = AccentCyan, modifier = Modifier.size(14.dp))
                                    }
                                }
                                Text(subtitle, color = if (currentRadio != null) LiveRed else Color(0xFFA0A0B8), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (isLoadingAudio) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp, color = AccentCyan)
                            } else {
                                IconButton(onClick = { player?.let { if (it.isPlaying) it.pause() else it.play() } }) {
                                    Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = "Play/Pause", tint = Color.White)
                                }
                                if (currentRadio == null) {
                                    IconButton(onClick = { playNext() }, enabled = currentIndex + 1 < queue.size) {
                                        Icon(Icons.Default.SkipNext, contentDescription = "Próxima", tint = if (currentIndex + 1 < queue.size) Color.White else Color.DarkGray)
                                    }
                                }
                            }
                        }
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().height(2.5.dp),
                            color = if (currentRadio != null) LiveRed else AccentCyan,
                            trackColor = Color(0x33FFFFFF)
                        )
                    }
                }

                NavigationBar(containerColor = Color(0xFF0E0E16), tonalElevation = 0.dp) {
                    NavigationBarItem(
                        selected = bottomTab == BottomTab.HOME,
                        onClick = { bottomTab = BottomTab.HOME; selectedAlbum = null; selectedArtist = null; selectedPlaylist = null },
                        icon = { Icon(Icons.Default.Home, contentDescription = null) },
                        label = { Text("Novidades", fontSize = 11.sp) }
                    )
                    NavigationBarItem(
                        selected = bottomTab == BottomTab.PODCASTS,
                        onClick = { bottomTab = BottomTab.PODCASTS; selectedAlbum = null; selectedArtist = null; selectedPlaylist = null },
                        icon = { Icon(Icons.Default.Podcasts, contentDescription = null) },
                        label = { Text("Podcasts", fontSize = 11.sp) }
                    )
                    NavigationBarItem(
                        selected = bottomTab == BottomTab.RADIOS,
                        onClick = { bottomTab = BottomTab.RADIOS; selectedAlbum = null; selectedArtist = null; selectedPlaylist = null },
                        icon = { Icon(Icons.Default.Radio, contentDescription = null) },
                        label = { Text("Rádios", fontSize = 11.sp) }
                    )
                    NavigationBarItem(
                        selected = bottomTab == BottomTab.LIBRARY,
                        onClick = { bottomTab = BottomTab.LIBRARY; selectedAlbum = null; selectedArtist = null; selectedPlaylist = null },
                        icon = { Icon(Icons.Default.LibraryMusic, contentDescription = null) },
                        label = { Text("Biblioteca", fontSize = 11.sp) }
                    )
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF1A1133), BgDark, BgDark)))
                .padding(padding)
        ) {
            when {
                selectedAlbum != null -> {
                    val activeAlbum = selectedAlbum!!
                    AlbumDetailScreen(
                        album = activeAlbum, tracks = albumTracks, isLoading = isLoadingAlbum,
                        favTracks = favTracks, downloads = downloads, downloadingUrls = downloadingUrls,
                        currentTrackUrl = currentTrack?.url, flingBehavior = fastFling, onBack = { selectedAlbum = null },
                        onPlayAll = {
                            recordRecentAlbum(activeAlbum)
                            playFromQueue(albumTracks, 0)
                        },
                        onShuffle = {
                            recordRecentAlbum(activeAlbum)
                            playFromQueue(albumTracks.shuffled(), 0)
                        },
                        onTrackClick = { idx ->
                            recordRecentAlbum(activeAlbum)
                            playFromQueue(albumTracks, idx)
                        },
                        onToggleFav = ::toggleFavTrack,
                        onDownload = ::triggerDownload, onAddToPlaylist = { trackToAddToPlaylist = it }
                    )
                }

                selectedArtist != null -> {
                    val isFavArtist = favArtists.any { it.name.equals(selectedArtist!!.name, ignoreCase = true) }
                    ArtistDetailScreen(
                        artist = selectedArtist!!,
                        isFavorite = isFavArtist,
                        albums = artistAlbums,
                        tracks = artistTracks,
                        similarBands = artistSimilarBands,
                        similarSongs = artistSimilarSongs,
                        isLoading = isLoadingArtist,
                        favTracks = favTracks,
                        downloads = downloads,
                        downloadingUrls = downloadingUrls,
                        currentTrackUrl = currentTrack?.url,
                        flingBehavior = fastFling,
                        onBack = { selectedArtist = null },
                        onToggleFavArtist = { toggleFavArtist(selectedArtist!!) },
                        onPlayAll = { playFromQueue(artistTracks, 0) },
                        onAlbumClick = { openAlbum(it) },
                        onArtistClick = { openArtist(it) },
                        onTrackClick = { idx -> playFromQueue(artistTracks, idx) },
                        onSimilarTrackClick = { idx -> playFromQueue(artistSimilarSongs, idx) },
                        onToggleFavTrack = ::toggleFavTrack,
                        onDownload = ::triggerDownload,
                        onAddToPlaylist = { trackToAddToPlaylist = it }
                    )
                }

                selectedPlaylist != null -> {
                    PlaylistDetailScreen(
                        playlist = selectedPlaylist!!, favTracks = favTracks, downloads = downloads, downloadingUrls = downloadingUrls,
                        currentTrackUrl = currentTrack?.url, flingBehavior = fastFling, onBack = { selectedPlaylist = null },
                        onPlayAll = { playFromQueue(selectedPlaylist!!.tracks, 0) }, onShuffle = { playFromQueue(selectedPlaylist!!.tracks.shuffled(), 0) },
                        onDeletePlaylist = { deletePlaylist(selectedPlaylist!!) }, onTrackClick = { idx -> playFromQueue(selectedPlaylist!!.tracks, idx) },
                        onToggleFav = ::toggleFavTrack, onDownload = ::triggerDownload, onRemoveTrack = { removeTrackFromPlaylist(selectedPlaylist!!, it) }
                    )
                }

                // ABA PODCASTS
                bottomTab == BottomTab.PODCASTS -> {
                    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Text("Podcasts", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                        Spacer(Modifier.height(12.dp))
                        PrototypeSearchBar(
                            value = podcastQuery,
                            onValueChange = { podcastQuery = it },
                            placeholder = "Buscar podcasts (Flow, Podpah...)",
                            onSearch = {
                                if (podcastQuery.isBlank()) return@PrototypeSearchBar
                                scope.launch {
                                    isLoadingPodcasts = true
                                    podcasts = runCatching { YouTubeService.searchPodcasts("$podcastQuery podcast") }.getOrDefault(emptyList())
                                    isLoadingPodcasts = false
                                }
                            },
                            onClear = { podcastQuery = "" }
                        )
                        Spacer(Modifier.height(14.dp))
                        if (isLoadingPodcasts) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = AccentPurple) }
                        } else {
                            LazyColumn(flingBehavior = fastFling, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                itemsIndexed(podcasts) { idx, ep ->
                                    val savedPos = LibraryManager.getPodcastProgress(context, ep.url)
                                    TrackRow(
                                        track = ep, isCurrent = ep.url == currentTrack?.url && currentRadio == null,
                                        isFavorite = favTracks.any { it.url == ep.url }, isDownloaded = downloads.any { it.url == ep.url },
                                        isDownloading = ep.url in downloadingUrls,
                                        extraSubtitle = if (savedPos > 5000L) "Continuar em ${formatDuration(savedPos / 1000)}" else null,
                                        onClick = { playFromQueue(podcasts, idx) }, onToggleFav = { toggleFavTrack(ep) },
                                        onDownload = { triggerDownload(ep) }, onAddToPlaylist = { trackToAddToPlaylist = ep }
                                    )
                                }
                            }
                        }
                    }
                }

                // ABA RÁDIOS ONLINE
                bottomTab == BottomTab.RADIOS -> {
                    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Text("Rádios Online", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                        Spacer(Modifier.height(12.dp))
                        PrototypeSearchBar(
                            value = radioQuery,
                            onValueChange = { radioQuery = it },
                            placeholder = "Buscar rádio FM, notícias, esportes...",
                            onSearch = {
                                scope.launch {
                                    isLoadingRadios = true
                                    radios = if (radioQuery.isBlank()) RadioService.getTopBrazilRadios() else RadioService.searchBrazilRadios(radioQuery)
                                    isLoadingRadios = false
                                }
                            },
                            onClear = { radioQuery = "" }
                        )
                        Spacer(Modifier.height(14.dp))
                        if (isLoadingRadios) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = AccentPurple) }
                        } else {
                            LazyColumn(flingBehavior = fastFling, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(radios) { station ->
                                    val isSelected = currentRadio?.streamUrl == station.streamUrl
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(if (isSelected) CardHighlight else CardDark)
                                            .border(1.dp, BorderGlass, RoundedCornerShape(14.dp))
                                            .clickable { playRadio(station) }
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        AsyncImage(
                                            model = station.favicon, contentDescription = station.name,
                                            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF222230)),
                                            contentScale = ContentScale.Crop
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(station.name, color = if (isSelected) AccentCyan else Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            val info = listOf(station.state, station.tags).filter { it.isNotBlank() }.joinToString(" • ")
                                            Text(info, color = Color.Gray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Text(
                                            text = "AO VIVO", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (isSelected) LiveRed else Color(0xFF2A2A38)).padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // ABA BIBLIOTECA
                bottomTab == BottomTab.LIBRARY -> {
                    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Sua Biblioteca", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                            FilledTonalButton(
                                onClick = { showCreatePlaylistDialog = true },
                                colors = ButtonDefaults.filledTonalButtonColors(containerColor = AccentPurple, contentColor = Color.White)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Nova Playlist")
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(LibraryFilter.entries) { tab ->
                                PillChip(label = tab.label, selected = libraryFilter == tab, onClick = { libraryFilter = tab })
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        LazyColumn(flingBehavior = fastFling, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            when (libraryFilter) {
                                LibraryFilter.PLAYLISTS -> {
                                    if (playlists.isEmpty()) item { Text("Nenhuma playlist criada ainda.", color = Color.Gray) }
                                    else items(playlists) { pl ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CardDark).border(1.dp, BorderGlass, RoundedCornerShape(14.dp)).clickable { selectedPlaylist = pl }.padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier.size(50.dp).clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(listOf(AccentPurple, Color(0xFF311B92)))),
                                                contentAlignment = Alignment.Center
                                            ) { Icon(Icons.Default.LibraryMusic, contentDescription = null, tint = Color.White) }
                                            Spacer(Modifier.width(12.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(pl.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                                Text("${pl.tracks.size} músicas", color = Color.Gray, fontSize = 12.sp)
                                            }
                                            IconButton(onClick = { deletePlaylist(pl) }) { Icon(Icons.Default.Delete, contentDescription = "Apagar", tint = Color.Gray) }
                                        }
                                    }
                                }
                                LibraryFilter.RECENT_ALBUMS -> {
                                    if (recentAlbums.isEmpty()) {
                                        item { Text("Nenhum álbum ouvido recentemente.", color = Color.Gray) }
                                    } else {
                                        items(recentAlbums) { album ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(CardDark)
                                                    .border(1.dp, BorderGlass, RoundedCornerShape(14.dp))
                                                    .clickable { openAlbum(album) }
                                                    .padding(10.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                AsyncImage(
                                                    model = album.thumbnailUrl,
                                                    contentDescription = album.title,
                                                    modifier = Modifier.size(54.dp).clip(RoundedCornerShape(10.dp)),
                                                    contentScale = ContentScale.Crop
                                                )
                                                Spacer(Modifier.width(12.dp))
                                                Column(Modifier.weight(1f)) {
                                                    Text(album.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(album.artist, color = Color(0xFF9A9AB0), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                Icon(Icons.Default.History, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(20.dp))
                                            }
                                        }
                                    }
                                }
                                LibraryFilter.FAV_TRACKS -> {
                                    if (favTracks.isEmpty()) item { Text("Nenhuma música favorita ainda.", color = Color.Gray) }
                                    else itemsIndexed(favTracks) { idx, track ->
                                        TrackRow(
                                            track = track, isCurrent = track.url == currentTrack?.url && currentRadio == null,
                                            isFavorite = true, isDownloaded = downloads.any { it.url == track.url }, isDownloading = track.url in downloadingUrls,
                                            onClick = { playFromQueue(favTracks, idx) }, onToggleFav = { toggleFavTrack(track) },
                                            onDownload = { triggerDownload(track) }, onAddToPlaylist = { trackToAddToPlaylist = track }
                                        )
                                    }
                                }
                                LibraryFilter.FAV_ARTISTS -> {
                                    if (favArtists.isEmpty()) item { Text("Nenhum artista favoritado.", color = Color.Gray) }
                                    else items(favArtists) { artist ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CardDark).border(1.dp, BorderGlass, RoundedCornerShape(14.dp)).clickable { openArtist(artist) }.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            AsyncImage(model = artist.thumbnailUrl, contentDescription = artist.name, modifier = Modifier.size(52.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                                            Spacer(Modifier.width(12.dp))
                                            Text(artist.name, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                            IconButton(onClick = { toggleFavArtist(artist) }) { Icon(Icons.Default.Favorite, contentDescription = "Remover", tint = Color(0xFFFF5252)) }
                                        }
                                    }
                                }
                                LibraryFilter.OFFLINE -> {
                                    if (downloads.isEmpty()) item { Text("Nenhuma música baixada ainda.", color = Color.Gray) }
                                    else {
                                        item {
                                            Button(onClick = { playFromQueue(downloads, 0) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = AccentPurple)) {
                                                Icon(Icons.Default.PlayArrow, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("Tocar todas offline (${downloads.size})")
                                            }
                                        }
                                        itemsIndexed(downloads) { idx, track ->
                                            TrackRow(
                                                track = track, isCurrent = track.url == currentTrack?.url && currentRadio == null,
                                                isFavorite = favTracks.any { it.url == track.url }, isDownloaded = true, isDownloading = false,
                                                onClick = { playFromQueue(downloads, idx) }, onToggleFav = { toggleFavTrack(track) },
                                                onDownload = { triggerDownload(track) }, onAddToPlaylist = { trackToAddToPlaylist = track }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // ABA NOVIDADES / PARECIDAS / BUSCA
                else -> {
                    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) {
                        // Cabeçalho SSD Music + Bluetooth + Perfil + Sobre + Atualizar
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Box(
                                    modifier = Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(listOf(AccentPurple, AccentCyan))),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.MusicNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                                }
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text("SSD Music", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                                    val displayName = userProfile?.name?.ifBlank { authSession?.nome } ?: authSession?.nome
                                    val subHeader = if (!displayName.isNullOrBlank()) {
                                        "Olá, $displayName • v${BuildConfig.VERSION_NAME}"
                                    } else {
                                        "v${BuildConfig.VERSION_NAME}"
                                    }
                                    Text(subHeader, color = AccentCyan, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { openBluetoothSettings(context) }, modifier = Modifier.size(38.dp)) {
                                    Icon(
                                        imageVector = if (isBtConnected) Icons.Default.BluetoothConnected else Icons.Default.Bluetooth,
                                        contentDescription = "Bluetooth",
                                        tint = if (isBtConnected) AccentCyan else Color(0xFFB0B0C3),
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                IconButton(onClick = { isEditingProfile = true }, modifier = Modifier.size(38.dp)) {
                                    Icon(
                                        imageVector = Icons.Default.AccountCircle,
                                        contentDescription = "Meu Perfil",
                                        tint = AccentCyan,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                IconButton(onClick = { showAboutScreen = true }, modifier = Modifier.size(38.dp)) {
                                    Icon(
                                        imageVector = Icons.Default.Info,
                                        contentDescription = "Sobre",
                                        tint = Color(0xFFB0B0C3),
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                if (!isShowingSearch) {
                                    IconButton(onClick = { reloadHome() }, modifier = Modifier.size(38.dp)) {
                                        Icon(Icons.Default.Refresh, contentDescription = "Atualizar", tint = Color(0xFFB0B0C3), modifier = Modifier.size(22.dp))
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        PrototypeSearchBar(
                            value = query,
                            onValueChange = { query = it; if (it.isBlank()) activeSearchQuery = "" },
                            placeholder = "Buscar músicas, álbuns ou bandas...",
                            onSearch = { runSearch(query) },
                            onClear = { query = ""; activeSearchQuery = "" }
                        )

                        // Carrossel de Estilos Musicais
                        if (!isShowingSearch) {
                            Spacer(Modifier.height(10.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(HOME_GENRES) { genre ->
                                    PillChip(
                                        label = genre,
                                        selected = selectedGenre == genre,
                                        onClick = {
                                            selectedGenre = genre
                                            reloadHome(userProfile, genre)
                                        }
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val filters = if (isShowingSearch) {
                                HomeFilter.entries.filterNot { it == HomeFilter.SIMILAR }
                            } else {
                                HomeFilter.entries
                            }
                            items(filters) { tab ->
                                PillChip(label = tab.label, selected = homeFilter == tab, onClick = { homeFilter = tab })
                            }
                        }

                        displayError?.let { Spacer(Modifier.height(6.dp)); Text(it, color = Color(0xFFFF6B6B), fontSize = 13.sp) }
                        Spacer(Modifier.height(12.dp))

                        val loading = if (isShowingSearch) isSearching else isLoadingHome
                        if (loading) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = AccentPurple) }
                        } else if (!isShowingSearch && homeFilter == HomeFilter.SIMILAR) {
                            // VISÃO DEDICADA: BANDAS PARECIDAS + NOVIDADES QUE VOCÊ PODE GOSTAR
                            LazyColumn(flingBehavior = fastFling, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                item {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(18.dp))
                                            .background(Brush.horizontalGradient(listOf(Color(0xFF311B92), Color(0xFF006064))))
                                            .border(1.dp, BorderGlass, RoundedCornerShape(18.dp))
                                            .padding(16.dp)
                                    ) {
                                        Column {
                                            Text("DESCOBERTA NO SEU ESTILO", color = AccentCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = homeFeed?.similarBandsTitle ?: "Bandas parecidas",
                                                color = Color.White,
                                                fontSize = 19.sp,
                                                fontWeight = FontWeight.ExtraBold
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = "Bandas parecidas com o que você ouve e novidades que você pode gostar.",
                                                color = Color(0xFFD0D0E0),
                                                fontSize = 12.sp
                                            )
                                            Spacer(Modifier.height(12.dp))
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(
                                                    onClick = { if (similarNewReleases.isNotEmpty()) playFromQueue(similarNewReleases, 0) },
                                                    enabled = similarNewReleases.isNotEmpty() && !isRefreshingSimilar,
                                                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF1A1133)),
                                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                                ) {
                                                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Tocar novidades", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                                }
                                                OutlinedButton(
                                                    onClick = { refreshSimilarOnly() },
                                                    enabled = !isRefreshingSimilar,
                                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                                ) {
                                                    if (isRefreshingSimilar) {
                                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = AccentCyan)
                                                    } else {
                                                        Icon(Icons.Default.Refresh, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(16.dp))
                                                    }
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("Outras bandas", color = Color.White, fontSize = 13.sp)
                                                }
                                            }
                                        }
                                    }
                                }

                                if (isRefreshingSimilar) {
                                    item {
                                        Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                                            CircularProgressIndicator(color = AccentCyan)
                                        }
                                    }
                                } else {
                                    if (similarBands.isNotEmpty()) {
                                        item {
                                            Text("Bandas no mesmo estilo (${similarBands.size})", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                            Spacer(Modifier.height(10.dp))
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                                items(similarBands) { artist ->
                                                    val isFav = favArtists.any { it.name.equals(artist.name, ignoreCase = true) }
                                                    Column(
                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                        modifier = Modifier
                                                            .width(104.dp)
                                                            .clip(RoundedCornerShape(14.dp))
                                                            .background(CardDark)
                                                            .border(1.dp, BorderGlass, RoundedCornerShape(14.dp))
                                                            .clickable { openArtist(artist) }
                                                            .padding(10.dp)
                                                    ) {
                                                        Box {
                                                            AsyncImage(
                                                                model = artist.thumbnailUrl,
                                                                contentDescription = artist.name,
                                                                modifier = Modifier.size(72.dp).clip(CircleShape).border(1.5.dp, AccentCyan.copy(alpha = 0.7f), CircleShape).background(CardHighlight),
                                                                contentScale = ContentScale.Crop
                                                            )
                                                            Icon(
                                                                imageVector = if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                                                contentDescription = "Favoritar",
                                                                tint = if (isFav) Color(0xFFFF5252) else Color.White,
                                                                modifier = Modifier
                                                                    .align(Alignment.BottomEnd)
                                                                    .size(22.dp)
                                                                    .clip(CircleShape)
                                                                    .background(Color(0xCC14141F))
                                                                    .clickable { toggleFavArtist(artist) }
                                                                    .padding(3.dp)
                                                            )
                                                        }
                                                        Spacer(Modifier.height(6.dp))
                                                        Text(artist.name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    if (similarNewReleases.isNotEmpty()) {
                                        item {
                                            Text("Novidades que você pode gostar", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                        }
                                        itemsIndexed(similarNewReleases) { idx, track ->
                                            TrackRow(
                                                track = track,
                                                isCurrent = track.url == currentTrack?.url && currentRadio == null,
                                                isFavorite = favTracks.any { it.url == track.url },
                                                isDownloaded = downloads.any { it.url == track.url },
                                                isDownloading = track.url in downloadingUrls,
                                                onClick = { playFromQueue(similarNewReleases, idx) },
                                                onToggleFav = { toggleFavTrack(track) },
                                                onDownload = { triggerDownload(track) },
                                                onAddToPlaylist = { trackToAddToPlaylist = track }
                                            )
                                        }
                                    } else {
                                        item {
                                            Text(
                                                text = "Toque em \"Outras bandas\" ou adicione suas bandas favoritas no perfil para descobrir mais novidades.",
                                                color = Color.Gray,
                                                fontSize = 13.sp
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            LazyColumn(flingBehavior = fastFling, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                // 1. Banner de Destaque dinâmico
                                if (!isShowingSearch && homeFilter == HomeFilter.ALL && displaySongs.isNotEmpty()) {
                                    val bannerTag = if (selectedGenre != "Para Você") selectedGenre.uppercase() else "PARA VOCÊ"
                                    val bannerTitle = when {
                                        selectedGenre != "Para Você" -> "As melhores de $selectedGenre agora"
                                        userProfile != null && (userProfile!!.genres.isNotEmpty() || userProfile!!.bands.isNotEmpty()) -> "Novidades escolhidas no seu estilo"
                                        else -> "As mais tocadas agora no Brasil"
                                    }
                                    item {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(18.dp))
                                                .background(Brush.horizontalGradient(listOf(Color(0xFF4A148C), Color(0xFF1A237E))))
                                                .border(1.dp, BorderGlass, RoundedCornerShape(18.dp))
                                                .padding(16.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(bannerTag, color = AccentCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                                    Spacer(Modifier.height(4.dp))
                                                    Text(bannerTitle, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                                                    Spacer(Modifier.height(10.dp))
                                                    Button(
                                                        onClick = { playFromQueue(displaySongs, 0) },
                                                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF1A1133)),
                                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                                                    ) {
                                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                                        Spacer(Modifier.width(4.dp))
                                                        Text("Ouvir agora", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                                    }
                                                }
                                                Spacer(Modifier.width(12.dp))
                                                AsyncImage(
                                                    model = displaySongs.first().thumbnailUrl,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(84.dp).clip(RoundedCornerShape(14.dp)),
                                                    contentScale = ContentScale.Crop
                                                )
                                            }
                                        }
                                    }
                                }

                                // 1.5 Últimos Álbuns Ouvidos
                                if (!isShowingSearch && (homeFilter == HomeFilter.ALL || homeFilter == HomeFilter.ALBUMS) && recentAlbums.isNotEmpty()) {
                                    item {
                                        Text("Últimos álbuns ouvidos", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.height(8.dp))
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            items(recentAlbums) { album ->
                                                AlbumCard(
                                                    album = album,
                                                    badgeText = "RECENTE",
                                                    badgeColor = Color(0xFF00897B),
                                                    onClick = { openAlbum(album) }
                                                )
                                            }
                                        }
                                    }
                                }

                                // 2. Bandas parecidas + botão Trocar
                                if (!isShowingSearch && (homeFilter == HomeFilter.ALL || homeFilter == HomeFilter.ARTISTS) && similarBands.isNotEmpty()) {
                                    item {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = homeFeed?.similarBandsTitle ?: "Bandas parecidas",
                                                color = Color.White,
                                                fontSize = 18.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(CardDark)
                                                    .border(1.dp, BorderGlass, RoundedCornerShape(12.dp))
                                                    .clickable(enabled = !isRefreshingSimilar) { refreshSimilarOnly() }
                                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                                            ) {
                                                if (isRefreshingSimilar) {
                                                    CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp, color = AccentCyan)
                                                } else {
                                                    Icon(Icons.Default.Refresh, contentDescription = "Trocar", tint = AccentCyan, modifier = Modifier.size(14.dp))
                                                }
                                                Spacer(Modifier.width(4.dp))
                                                Text("Trocar", color = AccentCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                        Spacer(Modifier.height(10.dp))
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                            items(similarBands) { artist ->
                                                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(88.dp).clickable { openArtist(artist) }) {
                                                    AsyncImage(
                                                        model = artist.thumbnailUrl, contentDescription = artist.name,
                                                        modifier = Modifier.size(80.dp).clip(CircleShape).border(1.5.dp, AccentCyan.copy(alpha = 0.7f), CircleShape).background(CardDark),
                                                        contentScale = ContentScale.Crop
                                                    )
                                                    Spacer(Modifier.height(6.dp))
                                                    Text(artist.name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                        }
                                    }
                                }

                                // 2.5 Novidades de bandas parecidas (preview na aba Tudo)
                                if (!isShowingSearch && homeFilter == HomeFilter.ALL && similarNewReleases.isNotEmpty()) {
                                    item {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("Novidades que você pode gostar", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                            Text(
                                                text = "Ver todas",
                                                color = AccentCyan,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.clickable { homeFilter = HomeFilter.SIMILAR }
                                            )
                                        }
                                    }
                                    itemsIndexed(similarNewReleases.take(5)) { idx, track ->
                                        TrackRow(
                                            track = track,
                                            isCurrent = track.url == currentTrack?.url && currentRadio == null,
                                            isFavorite = favTracks.any { it.url == track.url },
                                            isDownloaded = downloads.any { it.url == track.url },
                                            isDownloading = track.url in downloadingUrls,
                                            onClick = { playFromQueue(similarNewReleases, idx) },
                                            onToggleFav = { toggleFavTrack(track) },
                                            onDownload = { triggerDownload(track) },
                                            onAddToPlaylist = { trackToAddToPlaylist = track }
                                        )
                                    }
                                }

                                // 3. Catálogo: Álbuns para você
                                if (!isShowingSearch && (homeFilter == HomeFilter.ALL || homeFilter == HomeFilter.ALBUMS) && forYouAlbums.isNotEmpty()) {
                                    item {
                                        Text("Álbuns para você", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.height(8.dp))
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            items(forYouAlbums) { album ->
                                                AlbumCard(
                                                    album = album,
                                                    badgeText = "PARA VOCÊ",
                                                    badgeColor = Color(0xFF00838F),
                                                    onClick = { openAlbum(album) }
                                                )
                                            }
                                        }
                                    }
                                }

                                // 4. Catálogo: Mixes de Músicas
                                if (!isShowingSearch && (homeFilter == HomeFilter.ALL || homeFilter == HomeFilter.ALBUMS) && musicMixes.isNotEmpty()) {
                                    item {
                                        Text("Mixes de Músicas", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.height(8.dp))
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            items(musicMixes) { mix ->
                                                AlbumCard(
                                                    album = mix,
                                                    badgeText = "MIX",
                                                    badgeColor = Color(0xFF6200EA),
                                                    onClick = { openAlbum(mix) }
                                                )
                                            }
                                        }
                                    }
                                }

                                // 5. Novos Álbuns (ou Álbuns na busca)
                                if ((homeFilter == HomeFilter.ALL || homeFilter == HomeFilter.ALBUMS) && displayAlbums.isNotEmpty()) {
                                    item {
                                        Text(if (isShowingSearch) "Álbuns" else "Novos Álbuns", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.height(8.dp))
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            items(displayAlbums) { album ->
                                                AlbumCard(
                                                    album = album,
                                                    badgeText = if (!isShowingSearch) "NOVO" else null,
                                                    badgeColor = AccentPurple,
                                                    onClick = { openAlbum(album) }
                                                )
                                            }
                                        }
                                    }
                                }

                                // 6. Sugestões de Bandas
                                if ((homeFilter == HomeFilter.ALL || homeFilter == HomeFilter.ARTISTS) && displayArtists.isNotEmpty()) {
                                    item {
                                        Text(if (isShowingSearch) "Bandas e Artistas" else "Sugestões de Bandas", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.height(10.dp))
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                            items(displayArtists) { artist ->
                                                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(88.dp).clickable { openArtist(artist) }) {
                                                    AsyncImage(
                                                        model = artist.thumbnailUrl, contentDescription = artist.name,
                                                        modifier = Modifier.size(80.dp).clip(CircleShape).border(1.5.dp, AccentPurple.copy(alpha = 0.6f), CircleShape).background(CardDark),
                                                        contentScale = ContentScale.Crop
                                                    )
                                                    Spacer(Modifier.height(6.dp))
                                                    Text(artist.name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                        }
                                    }
                                }

                                // 7. Músicas / Novidades & Em Alta
                                if ((homeFilter == HomeFilter.ALL || homeFilter == HomeFilter.SONGS) && displaySongs.isNotEmpty()) {
                                    item { Text(if (isShowingSearch) "Músicas" else "Novidades & Em Alta", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                                    itemsIndexed(displaySongs) { idx, track ->
                                        TrackRow(
                                            track = track, isCurrent = track.url == currentTrack?.url && currentRadio == null,
                                            isFavorite = favTracks.any { it.url == track.url }, isDownloaded = downloads.any { it.url == track.url },
                                            isDownloading = track.url in downloadingUrls,
                                            onClick = { playFromQueue(displaySongs, idx) }, onToggleFav = { toggleFavTrack(track) },
                                            onDownload = { triggerDownload(track) }, onAddToPlaylist = { trackToAddToPlaylist = track }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Player Expandido
    if (showExpandedPlayer && currentTrack != null && currentRadio == null) {
        ModalBottomSheet(
            onDismissRequest = {
                showExpandedPlayer = false
                if (isVideoMode) playFromQueue(queue, currentIndex, forceVideo = false, resumePosMs = currentPosMs)
            },
            containerColor = Color(0xFF10101A)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Spacer(Modifier.width(40.dp))
                    Row(
                        modifier = Modifier.clip(RoundedCornerShape(22.dp)).background(CardDark).border(1.dp, BorderGlass, RoundedCornerShape(22.dp)).padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        PillChip(label = "Áudio", selected = !isVideoMode, onClick = { if (isVideoMode) playFromQueue(queue, currentIndex, forceVideo = false, resumePosMs = currentPosMs) })
                        PillChip(label = "Videoclipe", selected = isVideoMode, onClick = { if (!isVideoMode) playFromQueue(queue, currentIndex, forceVideo = true, resumePosMs = currentPosMs) })
                    }
                    IconButton(onClick = { openBluetoothSettings(context) }) {
                        Icon(
                            imageVector = if (isBtConnected) Icons.Default.BluetoothConnected else Icons.Default.Bluetooth,
                            contentDescription = "Bluetooth",
                            tint = if (isBtConnected) AccentCyan else Color.Gray
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                if (isVideoMode && player != null) {
                    AndroidView(
                        factory = { ctx -> PlayerView(ctx).apply { this.player = player; useController = false } },
                        update = { view -> view.player = player },
                        modifier = Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black)
                    )
                } else {
                    AsyncImage(
                        model = currentTrack.thumbnailUrl, contentDescription = null,
                        modifier = Modifier.size(200.dp).clip(RoundedCornerShape(20.dp)).border(1.dp, BorderGlass, RoundedCornerShape(20.dp)),
                        contentScale = ContentScale.Crop
                    )
                }

                Spacer(Modifier.height(14.dp))
                Text(currentTrack.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(currentTrack.artist, color = Color(0xFFA0A0B8), fontSize = 14.sp, maxLines = 1)

                if (currentTrack.isPodcast) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1f, 1.25f, 1.5f, 2f).forEach { spd ->
                            PillChip(label = "${spd}x", selected = playbackSpeed == spd, onClick = { PlaybackService.setPlaybackSpeed(spd) })
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                val maxDur = durationMs.coerceAtLeast(1L)
                Slider(
                    value = currentPosMs.toFloat().coerceIn(0f, maxDur.toFloat()),
                    onValueChange = { newPos -> currentPosMs = newPos.toLong(); player?.seekTo(newPos.toLong()) },
                    valueRange = 0f..maxDur.toFloat(),
                    colors = SliderDefaults.colors(thumbColor = AccentCyan, activeTrackColor = AccentPurple)
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatDuration(currentPosMs / 1000), color = Color.Gray, fontSize = 11.sp)
                    Text(formatDuration(maxDur / 1000), color = Color.Gray, fontSize = 11.sp)
                }

                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    IconButton(onClick = { toggleFavTrack(currentTrack) }) {
                        val isFav = favTracks.any { it.url == currentTrack.url }
                        Icon(if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, contentDescription = null, tint = if (isFav) Color(0xFFFF5252) else Color.Gray)
                    }
                    IconButton(onClick = { playPrevious() }, enabled = currentIndex > 0) {
                        Icon(Icons.Default.SkipPrevious, contentDescription = "Anterior", tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                    Box(
                        modifier = Modifier.size(60.dp).clip(CircleShape).background(Brush.linearGradient(listOf(AccentPurple, AccentCyan))).clickable { player?.let { if (it.isPlaying) it.pause() else it.play() } },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                    IconButton(onClick = { playNext() }, enabled = currentIndex + 1 < queue.size) {
                        Icon(Icons.Default.SkipNext, contentDescription = "Próxima", tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                    IconButton(onClick = { triggerDownload(currentTrack) }) {
                        val isDown = downloads.any { it.url == currentTrack.url }
                        Icon(if (isDown) Icons.Default.DownloadDone else Icons.Default.Download, contentDescription = "Baixar", tint = if (isDown) OfflineGreen else Color.Gray)
                    }
                }

                // Controle de Volume Extra (Booster)
                Spacer(Modifier.height(12.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CardDark)
                        .border(1.dp, if (boostPercent > 0) AccentCyan.copy(alpha = 0.45f) else BorderGlass, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable {
                                PlaybackService.setVolumeBoost(if (boostPercent > 0) 0 else 50)
                            }
                        ) {
                            Icon(
                                imageVector = if (boostPercent > 0) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                                contentDescription = "Volume Extra",
                                tint = if (boostPercent > 0) OfflineGreen else Color.Gray,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Volume Extra", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            text = if (boostPercent == 0) "Normal" else "+$boostPercent%",
                            color = if (boostPercent > 0) OfflineGreen else Color(0xFF9A9AB0),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Slider(
                        value = boostPercent.toFloat(),
                        onValueChange = { PlaybackService.setVolumeBoost(it.toInt()) },
                        valueRange = 0f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = if (boostPercent > 0) OfflineGreen else Color.Gray,
                            activeTrackColor = OfflineGreen
                        )
                    )
                    if (boostPercent >= 75) {
                        Text(
                            text = "Use com moderação em fones de ouvido.",
                            color = Color(0xFFFFCA28),
                            fontSize = 11.sp
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text("Fila (${queue.size})", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Start))
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    queue.forEachIndexed { idx, item ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (idx == currentIndex) CardHighlight else Color.Transparent).clickable { playFromQueue(queue, idx) }.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${idx + 1}.", color = Color.Gray, modifier = Modifier.width(26.dp), fontSize = 13.sp)
                            Column(Modifier.weight(1f)) {
                                Text(item.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                                Text(item.artist, color = Color.Gray, maxLines = 1, fontSize = 12.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }

    if (showCreatePlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
            title = { Text("Nova Playlist") },
            text = { OutlinedTextField(value = newPlaylistName, onValueChange = { newPlaylistName = it }, placeholder = { Text("Ex: Treino, Viagem...") }, singleLine = true) },
            confirmButton = { Button(onClick = { createPlaylist(newPlaylistName); newPlaylistName = ""; showCreatePlaylistDialog = false }) { Text("Criar") } },
            dismissButton = { TextButton(onClick = { showCreatePlaylistDialog = false }) { Text("Cancelar") } }
        )
    }

    trackToAddToPlaylist?.let { track ->
        AlertDialog(
            onDismissRequest = { trackToAddToPlaylist = null },
            title = { Text("Adicionar à Playlist") },
            text = {
                if (playlists.isEmpty()) Text("Você ainda não tem playlists. Crie uma na aba Biblioteca.")
                else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    playlists.forEach { pl ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(CardDark).clickable { addTrackToPlaylist(pl, track); trackToAddToPlaylist = null }.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.LibraryMusic, contentDescription = null, tint = AccentPurple)
                            Spacer(Modifier.width(10.dp))
                            Text(pl.name, color = Color.White, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { trackToAddToPlaylist = null; showCreatePlaylistDialog = true }) { Text("+ Nova Playlist") } },
            dismissButton = { TextButton(onClick = { trackToAddToPlaylist = null }) { Text("Fechar") } }
        )
    }

    updateInfo?.let { info ->
        AlertDialog(
            onDismissRequest = { if (!isDownloadingUpdate) updateInfo = null },
            title = { Text("Atualização disponível (${info.tagName})") },
            text = {
                if (isDownloadingUpdate) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (updateProgress >= 100) "Abrindo instalador..." else "Baixando nova versão...",
                                color = Color.White,
                                fontSize = 14.sp
                            )
                            if (updateProgress >= 0) {
                                Text(
                                    text = "$updateProgress%",
                                    color = AccentCyan,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                            }
                        }
                        if (updateProgress >= 0) {
                            LinearProgressIndicator(
                                progress = { updateProgress / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = AccentCyan,
                                trackColor = Color(0x33FFFFFF)
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = AccentCyan,
                                trackColor = Color(0x33FFFFFF)
                            )
                        }
                    }
                } else {
                    Text("Uma nova versão do SSD Music está pronta para instalar.")
                }
            },
            confirmButton = {
                if (!isDownloadingUpdate) {
                    Button(onClick = {
                        scope.launch {
                            isDownloadingUpdate = true
                            updateProgress = 0
                            val ok = UpdateManager.downloadAndInstall(
                                context = context,
                                apkUrl = info.apkUrl,
                                onProgress = { pct -> updateProgress = pct }
                            )
                            isDownloadingUpdate = false
                            if (ok) updateInfo = null
                        }
                    }) { Text("Atualizar agora") }
                }
            },
            dismissButton = {
                if (!isDownloadingUpdate) {
                    TextButton(onClick = { updateInfo = null }) { Text("Depois") }
                }
            }
        )
    }
}

@Composable
private fun AlbumCard(
    album: Album,
    badgeText: String? = null,
    badgeColor: Color = AccentPurple,
    onClick: () -> Unit
) {
    Column(modifier = Modifier.width(138.dp).clickable { onClick() }) {
        Box {
            AsyncImage(
                model = album.thumbnailUrl, contentDescription = album.title,
                modifier = Modifier.size(138.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, BorderGlass, RoundedCornerShape(16.dp)).background(CardDark),
                contentScale = ContentScale.Crop
            )
            if (badgeText != null) {
                Text(
                    text = badgeText, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp).clip(RoundedCornerShape(6.dp)).background(badgeColor).padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(album.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(album.artist, color = Color(0xFF9A9AB0), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ArtistDetailScreen(
    artist: Artist,
    isFavorite: Boolean,
    albums: List<Album>,
    tracks: List<Track>,
    similarBands: List<Artist>,
    similarSongs: List<Track>,
    isLoading: Boolean,
    favTracks: List<Track>,
    downloads: List<Track>,
    downloadingUrls: Set<String>,
    currentTrackUrl: String?,
    flingBehavior: FlingBehavior,
    onBack: () -> Unit,
    onToggleFavArtist: () -> Unit,
    onPlayAll: () -> Unit,
    onAlbumClick: (Album) -> Unit,
    onArtistClick: (Artist) -> Unit,
    onTrackClick: (Int) -> Unit,
    onSimilarTrackClick: (Int) -> Unit,
    onToggleFavTrack: (Track) -> Unit,
    onDownload: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White) }
            IconButton(onClick = onToggleFavArtist) {
                Icon(if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, contentDescription = "Favoritar", tint = if (isFavorite) Color(0xFFFF5252) else Color.White)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(model = artist.thumbnailUrl, contentDescription = artist.name, modifier = Modifier.size(92.dp).clip(CircleShape).border(2.dp, AccentPurple, CircleShape), contentScale = ContentScale.Crop)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(artist.name, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Button(onClick = onPlayAll, enabled = tracks.isNotEmpty(), colors = ButtonDefaults.buttonColors(containerColor = AccentPurple)) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null); Spacer(Modifier.width(4.dp)); Text("Tocar principais")
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        if (isLoading) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = AccentPurple) }
        else LazyColumn(flingBehavior = flingBehavior, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (albums.isNotEmpty()) {
                item {
                    Text("Álbuns", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(albums) { album -> AlbumCard(album = album, onClick = { onAlbumClick(album) }) } }
                    Spacer(Modifier.height(8.dp))
                }
            }
            if (tracks.isNotEmpty()) {
                item { Text("Músicas", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                itemsIndexed(tracks) { idx, track ->
                    TrackRow(
                        track = track, isCurrent = track.url == currentTrackUrl, isFavorite = favTracks.any { it.url == track.url },
                        isDownloaded = downloads.any { it.url == track.url }, isDownloading = track.url in downloadingUrls,
                        onClick = { onTrackClick(idx) }, onToggleFav = { onToggleFavTrack(track) }, onDownload = { onDownload(track) }, onAddToPlaylist = { onAddToPlaylist(track) }
                    )
                }
            }
            if (similarBands.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(6.dp))
                    Text("Bandas parecidas com ${artist.name}", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(similarBands) { simBand ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.width(88.dp).clickable { onArtistClick(simBand) }
                            ) {
                                AsyncImage(
                                    model = simBand.thumbnailUrl,
                                    contentDescription = simBand.name,
                                    modifier = Modifier.size(80.dp).clip(CircleShape).border(1.5.dp, AccentCyan.copy(alpha = 0.7f), CircleShape).background(CardDark),
                                    contentScale = ContentScale.Crop
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(simBand.name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
            if (similarSongs.isNotEmpty()) {
                item {
                    Text("Novidades no mesmo estilo", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                itemsIndexed(similarSongs.take(10)) { idx, track ->
                    TrackRow(
                        track = track, isCurrent = track.url == currentTrackUrl, isFavorite = favTracks.any { it.url == track.url },
                        isDownloaded = downloads.any { it.url == track.url }, isDownloading = track.url in downloadingUrls,
                        onClick = { onSimilarTrackClick(idx) }, onToggleFav = { onToggleFavTrack(track) }, onDownload = { onDownload(track) }, onAddToPlaylist = { onAddToPlaylist(track) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AlbumDetailScreen(
    album: Album, tracks: List<Track>, isLoading: Boolean, favTracks: List<Track>,
    downloads: List<Track>, downloadingUrls: Set<String>, currentTrackUrl: String?, flingBehavior: FlingBehavior,
    onBack: () -> Unit, onPlayAll: () -> Unit, onShuffle: () -> Unit, onTrackClick: (Int) -> Unit,
    onToggleFav: (Track) -> Unit, onDownload: (Track) -> Unit, onAddToPlaylist: (Track) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(model = album.thumbnailUrl, contentDescription = album.title, modifier = Modifier.size(106.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, BorderGlass, RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(album.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(album.artist, color = Color(0xFFA0A0B8), fontSize = 14.sp)
                Text("${tracks.size} faixas", color = Color.Gray, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onPlayAll, enabled = tracks.isNotEmpty(), modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = AccentPurple)) {
                Icon(Icons.Default.PlayArrow, contentDescription = null); Spacer(Modifier.width(4.dp)); Text("Tocar tudo")
            }
            OutlinedButton(onClick = onShuffle, enabled = tracks.isNotEmpty(), modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Shuffle, contentDescription = null); Spacer(Modifier.width(4.dp)); Text("Aleatório")
            }
        }
        Spacer(Modifier.height(12.dp))
        if (isLoading) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = AccentPurple) }
        else LazyColumn(flingBehavior = flingBehavior, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(tracks) { idx, track ->
                TrackRow(
                    track = track, trackNumber = idx + 1, isCurrent = track.url == currentTrackUrl, isFavorite = favTracks.any { it.url == track.url },
                    isDownloaded = downloads.any { it.url == track.url }, isDownloading = track.url in downloadingUrls,
                    onClick = { onTrackClick(idx) }, onToggleFav = { onToggleFav(track) }, onDownload = { onDownload(track) }, onAddToPlaylist = { onAddToPlaylist(track) }
                )
            }
        }
    }
}

@Composable
private fun PlaylistDetailScreen(
    playlist: UserPlaylist, favTracks: List<Track>, downloads: List<Track>, downloadingUrls: Set<String>,
    currentTrackUrl: String?, flingBehavior: FlingBehavior, onBack: () -> Unit, onPlayAll: () -> Unit,
    onShuffle: () -> Unit, onDeletePlaylist: () -> Unit, onTrackClick: (Int) -> Unit,
    onToggleFav: (Track) -> Unit, onDownload: (Track) -> Unit, onRemoveTrack: (Track) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White) }
            IconButton(onClick = onDeletePlaylist) { Icon(Icons.Default.Delete, contentDescription = "Apagar", tint = Color(0xFFFF6B6B)) }
        }
        Text(playlist.name, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
        Text("${playlist.tracks.size} músicas", color = Color.Gray, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onPlayAll, enabled = playlist.tracks.isNotEmpty(), modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = AccentPurple)) {
                Icon(Icons.Default.PlayArrow, contentDescription = null); Spacer(Modifier.width(4.dp)); Text("Tocar tudo")
            }
            OutlinedButton(onClick = onShuffle, enabled = playlist.tracks.isNotEmpty(), modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Shuffle, contentDescription = null); Spacer(Modifier.width(4.dp)); Text("Aleatório")
            }
        }
        Spacer(Modifier.height(12.dp))
        if (playlist.tracks.isEmpty()) Text("Playlist vazia.", color = Color.Gray)
        else LazyColumn(flingBehavior = flingBehavior, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(playlist.tracks) { idx, track ->
                TrackRow(
                    track = track, trackNumber = idx + 1, isCurrent = track.url == currentTrackUrl, isFavorite = favTracks.any { it.url == track.url },
                    isDownloaded = downloads.any { it.url == track.url }, isDownloading = track.url in downloadingUrls,
                    onClick = { onTrackClick(idx) }, onToggleFav = { onToggleFav(track) }, onDownload = { onDownload(track) },
                    onAddToPlaylist = { onRemoveTrack(track) }, isPlaylistRemoveMode = true
                )
            }
        }
    }
}

@Composable
private fun TrackRow(
    track: Track, trackNumber: Int? = null, isCurrent: Boolean, isFavorite: Boolean, isDownloaded: Boolean, isDownloading: Boolean,
    extraSubtitle: String? = null, onClick: () -> Unit, onToggleFav: () -> Unit, onDownload: () -> Unit,
    onAddToPlaylist: () -> Unit, isPlaylistRemoveMode: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (isCurrent) CardHighlight else CardDark)
            .border(1.dp, if (isCurrent) AccentPurple.copy(alpha = 0.5f) else BorderGlass, RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (trackNumber != null) {
            Text("$trackNumber", color = if (isCurrent) AccentCyan else Color.Gray, fontWeight = FontWeight.Bold, modifier = Modifier.width(26.dp))
        } else {
            AsyncImage(model = track.thumbnailUrl, contentDescription = null, modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
            Spacer(Modifier.width(10.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(track.title, color = if (isCurrent) AccentCyan else Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = listOf(track.artist, if (track.duration > 0) formatDuration(track.duration) else "").filter { it.isNotBlank() }.joinToString(" • ")
            Text(sub, color = Color(0xFF9A9AB0), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (extraSubtitle != null) {
                Text(extraSubtitle, color = AccentCyan, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (isDownloading) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp).padding(2.dp), strokeWidth = 2.dp, color = AccentCyan)
        } else {
            IconButton(onClick = onDownload, modifier = Modifier.size(34.dp)) {
                Icon(if (isDownloaded) Icons.Default.DownloadDone else Icons.Default.Download, contentDescription = "Offline", tint = if (isDownloaded) OfflineGreen else Color.Gray, modifier = Modifier.size(19.dp))
            }
        }
        IconButton(onClick = onAddToPlaylist, modifier = Modifier.size(34.dp)) {
            Icon(if (isPlaylistRemoveMode) Icons.Default.Close else Icons.Default.PlaylistAdd, contentDescription = "Playlist", tint = Color.Gray, modifier = Modifier.size(20.dp))
        }
        IconButton(onClick = onToggleFav, modifier = Modifier.size(34.dp)) {
            Icon(if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, contentDescription = "Favoritar", tint = if (isFavorite) Color(0xFFFF5252) else Color.Gray, modifier = Modifier.size(19.dp))
        }
    }
}
