package com.coffeelabs.monitor.guard

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coffeelabs.monitor.MainActivity
import com.coffeelabs.monitor.data.DocCheck.Level
import com.coffeelabs.monitor.data.LinkGate
import com.coffeelabs.monitor.data.SafeCheck

/**
 * 1.58.0: o Hélio como "App de navegação". O Android entrega aqui o link que outro app mandou abrir.
 * Esta tela NUNCA abre o site: confere o endereço ([LinkGate]) e
 *  - link limpo segue direto para o navegador de verdade (um aviso curto mostra o site);
 *  - link suspeito para numa folha com o motivo, e você decide.
 * Do pedido de fora só se lê o endereço (http/https): nada mais dele é usado nem repassado.
 * Ela não mostra nada do Hélio (conversa, gavetas, wallet) e não fica nos apps recentes.
 */
class LinkGateActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val raw = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString
        val v = LinkGate.decide(raw, LinkOut.mode(this))
        val report = v.report
        if (v.step == LinkGate.Step.REFUSE || report == null) {
            toast("Hélio: só abro links http e https.")
            finish()
            return
        }
        val browser = LinkOut.real(this)
        if (v.step == LinkGate.Step.PASS && browser != null && LinkOut.forward(this, v.url)) {
            toast(LinkGate.opening(report))
            finish()
            return
        }
        // link de golpe barrado fica registrado no cartão de avisos do Hélio (só o site, nunca o endereço inteiro)
        // no máximo alguns por vez: a tela é aberta por qualquer app, e um app não pode encher o cartão com isso
        if (report.level == Level.BAD && savedInstanceState == null && LinkOut.noticeAllowed(this)) runCatching {
            val site = LinkGate.site(report).take(80)
            HelioNotices.add(this, "link:$site", "🚨 Link suspeito barrado", "$site: ${report.findings.first().text.take(220)}", 2)
        }
        val browserName = browser?.let { LinkOut.label(this, it) }
        setContent {
            GateSheet(
                url = v.url,
                report = report,
                browser = browserName,
                onOpen = {
                    if (!LinkOut.forward(this, v.url)) toast("Não achei outro navegador para abrir o link.")
                    finish()
                },
                onAsk = {
                    // leva o endereço para a conversa do Hélio, pelo mesmo caminho do "Compartilhar → Hélio"
                    runCatching {
                        startActivity(
                            Intent(this, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, v.url)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                        )
                    }
                    finish()
                },
                onClose = { finish() },
            )
        }
        // toque que chega por baixo de uma janela de outro app (sobreposição) é ignorado: ninguém aperta "Abrir" por você
        runCatching { findViewById<android.view.View>(android.R.id.content)?.filterTouchesWhenObscured = true }
    }

    private fun toast(text: String) = runCatching { Toast.makeText(applicationContext, text, Toast.LENGTH_SHORT).show() }
}

private val Paper = Color(0xFF101218)
private val Ink = Color(0xFFFFFFFF)
private val Soft = Color(0xFFD7DAE2)
private val Dim = Color(0xFF8A90A0)
private val Piece = Color(0xFF22252E)
private val Bad = Color(0xFFFF6B6B)
private val Warn = Color(0xFFFFC14D)
private val Good = Color(0xFF6FD3A0)
private val Blue = Color(0xFF5AA9FF)

@Composable
private fun GateSheet(url: String, report: SafeCheck.LinkReport, browser: String?, onOpen: () -> Unit, onAsk: () -> Unit, onClose: () -> Unit) {
    val level = report.level
    val accent = when (level) { Level.BAD -> Bad; Level.WARN -> Warn; else -> Good }
    var armed by remember { mutableStateOf(false) }
    val outside = remember { MutableInteractionSource() }
    val inside = remember { MutableInteractionSource() }
    Box(
        Modifier.fillMaxSize().background(Color(0xB3000000)).clickable(interactionSource = outside, indication = null) { onClose() }.statusBarsPadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .background(Paper)
                .clickable(interactionSource = inside, indication = null) {} // toque na folha não fecha
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("HÉLIO · LINK CONFERIDO", color = Dim, fontSize = 11.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.SemiBold)
            Text("${LinkGate.icon(level)} ${LinkGate.head(level)}", color = accent, fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Piece).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("O site de verdade é", color = Dim, fontSize = 12.sp)
                Text(LinkGate.site(report), color = Ink, fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (report.dest != null) Text("passando por ${report.host}", color = Dim, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(LinkGate.short(url), color = Dim, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            report.findings.take(6).forEach { f ->
                Row(verticalAlignment = Alignment.Top) {
                    Text(LinkGate.icon(f.level), fontSize = 14.sp, lineHeight = 20.sp, color = Soft)
                    Spacer(Modifier.width(8.dp))
                    Text(f.text, color = Soft, fontSize = 14.sp, lineHeight = 20.sp)
                }
            }
            Text(LinkGate.NOTE, color = Dim, fontSize = 12.sp, lineHeight = 16.sp)
            Spacer(Modifier.height(2.dp))
            if (level == Level.BAD) {
                GateButton("Não abrir", Bad, Color(0xFF14141A), onClose)
                if (browser != null) GateButton(if (armed) "Toque de novo para abrir mesmo assim" else "Abrir mesmo assim", Piece, Bad) { if (armed) onOpen() else armed = true }
            } else {
                if (browser != null) GateButton("Abrir no $browser", Blue, Color(0xFF0B1220), onOpen)
                GateButton("Não abrir", Piece, Ink, onClose)
            }
            if (browser == null) Text("Não achei outro navegador instalado para abrir o link.", color = Warn, fontSize = 13.sp, lineHeight = 18.sp)
            GateButton("Perguntar ao Hélio", Color.Transparent, Blue, onAsk)
        }
    }
}

@Composable
private fun GateButton(text: String, bg: Color, fg: Color, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(bg).clickable(onClick = onClick).padding(vertical = 14.dp, horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
