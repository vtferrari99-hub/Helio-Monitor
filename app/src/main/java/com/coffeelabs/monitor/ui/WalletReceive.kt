package com.coffeelabs.monitor.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.coffeelabs.monitor.assistant.WalletBus
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.data.WalletKeys
import com.coffeelabs.monitor.guard.AppLock
import com.coffeelabs.monitor.store.SeedVault
import com.coffeelabs.monitor.store.WalletBackup
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.PrimaryButton
import com.coffeelabs.monitor.ui.kit.glass
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val rxShape = RoundedCornerShape(20.dp)
private val RxGold get() = if (com.coffeelabs.monitor.ui.theme.ThemeNow.night) Color(0xFFE9C46A) else Color(0xFF7A5600)

/** Passos da aba Receber. A frase (entropia) só existe na memória enquanto o passo está na tela. */
private sealed interface Rx {
    data object Home : Rx
    class Words(val entropy: ByteArray) : Rx
    class Quiz(val entropy: ByteArray, val positions: List<Int>) : Rx
    data object Import : Rx
    class Pass(val entropy: ByteArray, val imported: Boolean) : Rx
    data object Restore : Rx
    /** Backup no Drive (enviado agora ou aberto de lá): falta só a digital para guardar no chip. */
    class Ready(val payload: WalletKeys.Payload, val backupAt: Long, val fromDrive: Boolean) : Rx
}

private fun Rx.wipe() {
    when (this) {
        is Rx.Words -> entropy.fill(0)
        is Rx.Quiz -> entropy.fill(0)
        is Rx.Pass -> entropy.fill(0)
        is Rx.Ready -> payload.entropy.fill(0)
        else -> {}
    }
}

private fun dateOf(ms: Long): String =
    DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms))

private fun dateOf(rfc: String): String = runCatching { dateOf(Instant.parse(rfc).toEpochMilli()) }.getOrDefault(rfc.take(16))

/**
 * Aba Receber (1.2.0): a sua carteira Solana.
 * Sem carteira: criar (24 palavras), importar (12 a 24) ou restaurar do Drive.
 * Ordem fixa: o backup cifrado vai para o Drive e é conferido ANTES de a frase ir para o chip; sem Drive, nada é guardado.
 * Com carteira: endereço, QR, copiar e compartilhar; ver a frase (digital) e tirar a carteira do celular.
 */
@Composable
internal fun ReceiveTab(visible: Boolean, onConnectDrive: () -> Unit, onChanged: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<Rx>(Rx.Home) }
    var tick by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }

    val go: (Rx) -> Unit = { next -> if (next !== step) step.wipe(); step = next; note = null }
    // saiu da aba, trancou ou saiu do Hélio: a frase some da memória
    DisposableEffect(Unit) { onDispose { step.wipe(); WalletBus.longTask.value = false } }
    LaunchedEffect(visible) { if (!visible) go(Rx.Home) }
    // anotando ou digitando a frase: a tela não apaga e a trava por falta de toque espera mais
    val view = LocalView.current
    val writing = step is Rx.Words || step is Rx.Quiz || step is Rx.Import
    DisposableEffect(writing) {
        WalletBus.longTask.value = writing
        view.keepScreenOn = writing
        onDispose { view.keepScreenOn = false }
    }

    val words = remember { runCatching { SeedVault.words(ctx); true }.getOrDefault(false) }
    if (!words) {
        Text("A lista de palavras da Wallet não passou na conferência. Reinstale o Hélio pelo APK de teste.", style = T.small, color = p.bad)
        return
    }
    val has = remember(tick) { SeedVault.exists() }
    val address = remember(tick) { SeedVault.address() }
    // Drive pronto? (confere de novo a cada 3 s: você pode ter conectado agora)
    var drive by remember { mutableStateOf(WalletBackup.problem(ctx)) }
    LaunchedEffect(visible) { while (visible) { drive = WalletBackup.problem(ctx); delay(3_000) } }

    // guarda no chip com a digital (último passo de criar, importar e restaurar)
    val sealOnChip: (ByteArray, String, Long) -> Unit = { entropy, addr, backupAt ->
        val a = ctx.walletActivity()
        val cipher = runCatching { SeedVault.cipherToStore() }.getOrNull()
        if (a == null || cipher == null) note = "Não consegui preparar a chave do chip agora."
        else AppLock.promptBiometricCipher(
            a, "Guardar a carteira", "A frase fica no chip e só abre com a sua digital", cipher,
            onOk = { authed ->
                runCatching { SeedVault.store(authed, entropy, addr); SeedVault.markBackup(backupAt) }
                    .onSuccess { go(Rx.Home); tick++; onChanged() }
                    .onFailure { note = "Não guardei no chip: ${it.message}" }
            },
            onFail = { why -> note = if (why == AppLock.CANCELED) "Sem a digital eu não guardo no chip. Toque em \"Guardar no chip\" quando quiser." else "Não guardei: $why" },
        )
    }

    when (val s = step) {
        Rx.Home -> if (has && address != null) HasWallet(address, onChanged = { tick++; onChanged() }) else {
            // 1.17.2: há frase guardada mas o endereço não abriu. Criar ou importar troca a chave do chip e a frase
            // guardada deixa de abrir aqui: só siga com as 24 palavras ou o backup do Drive em mãos.
            if (has) Card {
                Text("A carteira guardada não abriu", style = T.bodyStrong, color = p.bad)
                Text("Existe uma frase no chip, mas o endereço dela não abriu. Criar ou importar SUBSTITUI a que está aqui. Só continue se você tem as 24 palavras no papel ou o backup do Drive: o caminho certo é \"Restaurar do Drive\" ou \"Importar frase que já tenho\".", style = T.small, color = p.muted)
            }
            Card {
                Text("Sua carteira Solana", style = T.title, color = p.text)
                Text("Ela nasce aqui, no seu celular: a frase secreta fica no chip, presa à sua digital. Nenhuma empresa guarda a frase.", style = T.body, color = p.text)
                Text("Antes de valer, uma cópia cifrada com uma senha que só você sabe vai para o seu Drive.", style = T.small, color = p.muted)
            }
            drive?.let { why ->
                Card {
                    Text("Primeiro o Drive", style = T.bodyStrong, color = p.warn)
                    Text("O backup da carteira vai para lá antes de tudo, e $why.", style = T.small, color = p.muted)
                    if ("conectado" in why) GhostButton("Conectar Drive", Modifier.fillMaxWidth(), onClick = onConnectDrive)
                }
            }
            val ready = drive == null
            PrimaryButton("Criar carteira nova", Modifier.fillMaxWidth(), enabled = ready) { go(Rx.Words(WalletKeys.newEntropy())) }
            GhostButton("Importar frase que já tenho", Modifier.fillMaxWidth()) { if (ready) go(Rx.Import) else note = "Conecte o Drive primeiro." }
            GhostButton("Restaurar do Drive", Modifier.fillMaxWidth()) { if (ready) go(Rx.Restore) else note = "Conecte o Drive primeiro." }
        }

        is Rx.Words -> {
            val list = remember(s) { WalletKeys.toWords(s.entropy) }
            Card {
                Text("Anote as 24 palavras no papel", style = T.title, color = p.text)
                Text("Na ordem, com a letra que dá para ler. Quem tem estas palavras tem o dinheiro: não fotografe, não mande para ninguém e não guarde no celular. O Hélio bloqueia print desta tela.", style = T.small, color = p.muted)
            }
            WordGrid(list)
            PrimaryButton("Anotei no papel", Modifier.fillMaxWidth()) { go(Rx.Quiz(s.entropy.copyOf(), WalletKeys.quiz(list.size))) }
            GhostButton("Cancelar", Modifier.fillMaxWidth()) { go(Rx.Home) }
        }

        is Rx.Quiz -> {
            val list = remember(s) { WalletKeys.toWords(s.entropy) }
            val typed = remember(s) { mutableStateOf(List(s.positions.size) { "" }) }
            Card {
                Text("Confere o papel", style = T.title, color = p.text)
                Text("Digite as palavras que o Hélio pedir, olhando o que você anotou.", style = T.small, color = p.muted)
                s.positions.forEachIndexed { i, pos ->
                    SecretField(typed.value[i], "Palavra ${pos + 1}", hidden = false) { v -> typed.value = typed.value.toMutableList().also { it[i] = v.trim().lowercase() } }
                }
            }
            PrimaryButton("Conferir", Modifier.fillMaxWidth(), enabled = typed.value.all { it.isNotBlank() }) {
                if (s.positions.withIndex().all { (i, pos) -> typed.value[i] == list[pos] }) go(Rx.Pass(s.entropy.copyOf(), imported = false))
                else note = "Alguma não bateu. Confira o papel (a ordem importa)."
            }
            GhostButton("Ver as palavras de novo", Modifier.fillMaxWidth()) { go(Rx.Words(s.entropy.copyOf())) }
        }

        Rx.Import -> {
            var text by remember { mutableStateOf("") }
            val parsed = WalletKeys.normalize(text)
            val problem = if (parsed.size < 12) null else runCatching { WalletKeys.toEntropy(parsed); null }.getOrElse { it.message }
            Card {
                Text("Importar frase", style = T.title, color = p.text)
                Text("Digite as 12 a 24 palavras da sua carteira (Phantom, Solflare…), separadas por espaço. O endereço sai igual ao de lá (caminho padrão da Phantom).", style = T.small, color = p.muted)
                SecretField(text, "palavra1 palavra2 palavra3 …", hidden = false, singleLine = false) { text = it }
                Text("${parsed.size} palavra(s)", style = T.small, color = p.muted)
                problem?.let { Text(it, style = T.small, color = p.bad) }
                if (parsed.isNotEmpty() && parsed.size < 12) WalletKeys.suggest(parsed.last()).takeIf { it.size in 2..4 }?.let { Text("Será: ${it.joinToString(", ")}?", style = T.small, color = p.muted) }
            }
            PrimaryButton("Continuar", Modifier.fillMaxWidth(), enabled = parsed.size in WalletKeys.COUNTS && problem == null) {
                val e = runCatching { WalletKeys.toEntropy(parsed) }.getOrNull()
                text = ""
                if (e != null) go(Rx.Pass(e, imported = true))
            }
            GhostButton("Cancelar", Modifier.fillMaxWidth()) { text = ""; go(Rx.Home) }
        }

        is Rx.Pass -> {
            var pass by remember(s) { mutableStateOf("") }
            var again by remember(s) { mutableStateOf("") }
            // 1.3.2: senha sorteada (5 palavras) aparece na tela para você anotar; some ao sair daqui
            var drawn by remember(s) { mutableStateOf<String?>(null) }
            val why = if (pass.isEmpty()) null else WalletKeys.passProblem(pass, again.takeIf { it.isNotEmpty() })
            Card {
                Text("Senha do backup da Wallet", style = T.title, color = p.text)
                Text("Ela cifra a cópia que vai para o Drive. O Hélio não guarda esta senha: sem ela (ou sem as palavras no papel) o backup não abre. Use uma diferente da do backup dos chats. Sequência, palavra comum ou ano não passam: o mais forte é sortear 5 palavras.", style = T.small, color = p.muted)
                GhostButton("Gerar senha (5 palavras)", Modifier.fillMaxWidth()) {
                    val g = com.coffeelabs.monitor.brain.PassStrength.generate(WalletKeys.wordList())
                    drawn = g; pass = g; again = g
                }
                drawn?.takeIf { it == pass }?.let {
                    Text("Anote no papel, junto com as 24 palavras (não é a mesma coisa):", style = T.small, color = p.muted)
                    Text(it, style = T.bodyStrong, color = p.text)
                }
                SecretField(pass, "Senha (12 ou mais caracteres)", hidden = drawn == null || drawn != pass) { pass = it; if (it != drawn) drawn = null }
                SecretField(again, "Repita a senha", hidden = drawn == null || drawn != pass) { again = it }
                why?.let { Text(it, style = T.small, color = p.bad) }
            }
            PrimaryButton(
                busy ?: "Mandar ao Drive e guardar no chip", Modifier.fillMaxWidth(),
                enabled = busy == null && pass.isNotEmpty() && again == pass && WalletKeys.passProblem(pass, again) == null,
            ) {
                val chars = pass.toCharArray()
                pass = ""; again = ""; drawn = null
                busy = "Cifrando e enviando…"
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        runCatching {
                            val addr = WalletKeys.address(WalletKeys.toWords(s.entropy))
                            val sealed = WalletKeys.seal(WalletKeys.Payload(s.entropy, addr, System.currentTimeMillis()), chars)
                            chars.fill('\u0000')
                            addr to WalletBackup.upload(ctx, sealed).getOrThrow()
                        }
                    }
                    busy = null
                    r.onSuccess { (addr, at) ->
                        val ready = Rx.Ready(WalletKeys.Payload(s.entropy.copyOf(), addr, at), at, fromDrive = false)
                        go(ready)
                        sealOnChip(ready.payload.entropy, addr, at)
                    }.onFailure { note = "Não guardei nada: ${it.message}. Tente de novo." }
                }
            }
            GhostButton("Cancelar", Modifier.fillMaxWidth()) { go(Rx.Home) }
        }

        Rx.Restore -> {
            var copies by remember { mutableStateOf<List<com.coffeelabs.monitor.web.DriveClient.Remote>?>(null) }
            var pass by remember { mutableStateOf("") }
            LaunchedEffect(Unit) {
                val got = withContext(Dispatchers.IO) { WalletBackup.list(ctx) }
                got.onSuccess { copies = it }.onFailure { note = "Não consegui ler o Drive: ${it.message}." ; copies = emptyList() }
            }
            Card {
                Text("Restaurar do Drive", style = T.title, color = p.text)
                when {
                    copies == null -> Text("Procurando o backup da Wallet no Drive…", style = T.small, color = p.muted)
                    copies!!.isEmpty() -> Text("Não achei backup da Wallet neste Drive.", style = T.small, color = p.warn)
                    else -> {
                        Text("Cópia mais nova: ${dateOf(copies!!.first().created)} (${copies!!.size} no Drive).", style = T.small, color = p.muted)
                        SecretField(pass, "Senha do backup da Wallet", hidden = true) { pass = it }
                    }
                }
            }
            if (!copies.isNullOrEmpty()) PrimaryButton(busy ?: "Abrir o backup", Modifier.fillMaxWidth(), enabled = busy == null && pass.isNotEmpty()) {
                val chars = pass.toCharArray()
                pass = ""
                busy = "Baixando e abrindo…"
                val id = copies!!.first().id
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        runCatching { WalletKeys.open(WalletBackup.download(ctx, id).getOrThrow(), chars) }.also { chars.fill('\u0000') }
                    }
                    busy = null
                    r.onSuccess { go(Rx.Ready(it, System.currentTimeMillis(), fromDrive = true)) }.onFailure { note = it.message }
                }
            }
            GhostButton("Cancelar", Modifier.fillMaxWidth()) { go(Rx.Home) }
        }

        is Rx.Ready -> {
            Card {
                Text(if (s.fromDrive) "Backup aberto ✓" else "Backup no Drive conferido ✓", style = T.title, color = p.good)
                Text(
                    if (s.fromDrive) "Este é o endereço da carteira guardada. Confere com o que você conhece:"
                    else "A cópia cifrada foi enviada e baixada de volta igualzinha. Falta a digital para a frase ir para o chip. Endereço:",
                    style = T.small, color = p.muted,
                )
                Text(WalletKeys.groups(s.payload.address), style = T.bodyStrong.copy(fontFamily = FontFamily.Monospace), color = p.text)
            }
            PrimaryButton("Guardar no chip com a digital", Modifier.fillMaxWidth()) { sealOnChip(s.payload.entropy, s.payload.address, s.backupAt) }
            GhostButton("Cancelar", Modifier.fillMaxWidth()) { go(Rx.Home) }
        }
    }
    note?.let { Text(it, style = T.small, color = if ("✓" in it) p.good else p.warn) }
}

/** A carteira já existe: endereço, QR, copiar, compartilhar, ver a frase e tirar do celular. */
@Composable
private fun HasWallet(address: String, onChanged: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var shown by remember { mutableStateOf<List<String>?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf(false) }
    // frase à mostra some sozinha em 60 s, e sempre ao sair
    DisposableEffect(Unit) { onDispose { shown = null } }
    LaunchedEffect(shown) { if (shown != null) { delay(60_000); shown = null } }

    Column(
        Modifier.fillMaxWidth().glass(p, rxShape, elevation = 10.dp).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Receber SOL, USDC e USDT", style = T.title, color = p.text)
        QrCode(address, Modifier.width(220.dp))
        Text(WalletKeys.groups(address), style = T.bodyStrong.copy(fontFamily = FontFamily.Monospace), color = p.text)
        Text("Só pela rede Solana. Cripto de outra rede (Ethereum, Bitcoin, Tron) mandada para cá se perde. USDT: peça \"rede Solana\" (o USDT da Tron ou da Ethereum não chega aqui).", style = T.small, color = p.warn)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Copiar", Modifier.weight(1f)) { copy(ctx, address); note = "Copiado. Quem colar confere o começo (${address.take(4)}) e o fim (${address.takeLast(4)})." }
            GhostButton("Compartilhar", Modifier.weight(1f)) {
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, address), "Meu endereço Solana").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
    // 1.16.0: um endereço de uso único por pagador; 1.17.0: o que chega volta sozinho para esta carteira
    OneUseReceive()
    val at = SeedVault.backedUpAt()
    Card {
        Text(if (at > 0) "Backup no Drive: ${dateOf(at)} ✓" else "Sem backup registrado neste celular", style = T.bodyStrong, color = if (at > 0) p.good else p.warn)
        Text("Frase no chip, presa à sua digital. Se cadastrar uma digital nova no celular, a chave deixa de valer e a carteira volta pelo Drive ou pelo papel.", style = T.small, color = p.muted)
    }

    val openSeed: (onOpen: (ByteArray) -> Unit) -> Unit = { onOpen ->
        val a = ctx.walletActivity()
        val c = runCatching { SeedVault.cipherToOpen() }
        if (a == null) note = "Não consegui pedir a digital agora."
        else c.onFailure { note = it.message }.onSuccess { cipher ->
            AppLock.promptBiometricCipher(
                a, "Abrir a frase secreta", "Só com a sua digital", cipher,
                onOk = { authed -> runCatching { SeedVault.open(authed) }.onSuccess(onOpen).onFailure { note = "Não abri: ${it.message}" } },
                onFail = { why -> if (why != AppLock.CANCELED) note = "Não abri: $why" },
            )
        }
    }

    val list = shown
    if (list != null) {
        Card {
            Text("Frase secreta (some em 60 s)", style = T.bodyStrong, color = p.text)
            Text("Confira com o papel. Não fotografe.", style = T.small, color = p.muted)
        }
        WordGrid(list)
        GhostButton("Esconder", Modifier.fillMaxWidth()) { shown = null }
    } else GhostButton("Ver frase secreta", Modifier.fillMaxWidth()) {
        openSeed { e -> shown = WalletKeys.toWords(e); e.fill(0) }
    }

    if (!asking) GhostButton("Tirar a carteira deste celular", Modifier.fillMaxWidth(), color = p.bad) { asking = true }
    else Card {
        Text("Tirar a carteira deste celular?", style = T.bodyStrong, color = p.text)
        Text(
            if (at > 0) "A frase sai do chip. O dinheiro continua na rede: volta pelo backup do Drive (com a senha) ou pelas palavras no papel."
            else "Atenção: não há backup registrado. Sem as palavras no papel, o dinheiro desta carteira se perde.",
            style = T.small, color = if (at > 0) p.muted else p.bad,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Não", Modifier.weight(1f)) { asking = false }
            GhostButton("Tirar (digital)", Modifier.weight(1f), color = p.bad) {
                val done = { SeedVault.forget(); asking = false; onChanged() }
                // a digital confirma abrindo a frase (prova que é você); depois o chip esquece a chave.
                // Chave invalidada por digital nova: a frase já não abre, então vale a digital comum.
                if (runCatching { SeedVault.cipherToOpen() }.exceptionOrNull() is SeedVault.Invalidated) {
                    ctx.walletActivity()?.let { a ->
                        AppLock.promptBiometric(a, "Tirar a carteira", onOk = done, onFail = { why -> if (why != AppLock.CANCELED) note = "Não tirei: $why" })
                    }
                } else openSeed { e -> e.fill(0); done() }
            }
        }
    }
    note?.let { Text(it, style = T.small, color = p.warn) }
}

private fun copy(ctx: Context, text: String) {
    val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText("Endereço Solana", text)
    // endereço é público: não é marcado como dado sensível
    if (Build.VERSION.SDK_INT >= 33) clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) }
    cm.setPrimaryClip(clip)
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().glass(p, rxShape, elevation = 8.dp).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

/** Palavras numeradas em duas colunas (1 a 12 à esquerda, 13 a 24 à direita). */
@Composable
private fun WordGrid(words: List<String>) {
    val p = LocalPalette.current
    val half = (words.size + 1) / 2
    Row(
        Modifier.fillMaxWidth().glass(p, rxShape, elevation = 8.dp).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        for (col in 0..1) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (i in col * half until minOf(words.size, (col + 1) * half)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${i + 1}".padStart(2), style = T.small.copy(fontFamily = FontFamily.Monospace), color = p.muted)
                Text(words[i], style = T.bodyStrong.copy(fontFamily = FontFamily.Monospace), color = p.text)
            }
        }
    }
}

/** QR do endereço (ZXing, feito no celular): quadrados pretos em fundo branco, com borda de 1 módulo. */
@Composable
internal fun QrCode(text: String, modifier: Modifier) {
    val matrix = remember(text) {
        QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
    }
    Box(modifier.aspectRatio(1f).background(Color.White, RoundedCornerShape(12.dp)).padding(10.dp)) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(1f).semantics { contentDescription = "QR do endereço Solana ${text.take(4)}…${text.takeLast(4)}" }) {
            val n = matrix.width
            val cell = size.width / n
            for (y in 0 until n) for (x in 0 until n) if (matrix.get(x, y)) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}

/** Campo da Wallet para frase e senha: sem sugestões nem aprendizado do teclado. */
@Composable
private fun SecretField(value: String, hint: String, hidden: Boolean, singleLine: Boolean = true, onChange: (String) -> Unit) {
    val p = LocalPalette.current
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        textStyle = T.body.copy(color = p.text),
        cursorBrush = SolidColor(RxGold),
        visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).glass(p, RoundedCornerShape(14.dp), elevation = 2.dp).padding(horizontal = 12.dp, vertical = 12.dp),
        decorationBox = { inner -> if (value.isEmpty()) Text(hint, style = T.body, color = p.muted); inner() },
    )
}
