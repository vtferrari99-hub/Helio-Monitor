package com.coffeelabs.monitor.guard

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coffeelabs.monitor.R
import com.coffeelabs.monitor.store.VaultIndex
import com.coffeelabs.monitor.store.VaultItem
import com.coffeelabs.monitor.store.HelioVault

/**
 * A gaveta Senhas aberta pelo teclado do Hélio (1.68.0). Pede a digital, mostra só os nomes e, no toque, entrega a senha
 * ao teclado (na memória) e fecha. A senha nunca aparece na tela, nem passa pela área de transferência.
 * Tela protegida contra print; não fica nos apps recentes; só o próprio Hélio abre (não exportada).
 */
class SecretPickActivity : ComponentActivity() {
    companion object { const val EXTRA_APP = "app" }

    private var items by mutableStateOf<List<VaultItem>?>(null)
    private var note by mutableStateOf("Confirme com a digital para ver as suas senhas.")
    /** A digital está na tela (em alguns celulares ela tira esta tela da frente: aí não fecha). */
    private var prompting = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val app = intent?.getStringExtra(EXTRA_APP)
        setContent { Sheet(app) }
        ask()
    }

    private fun ask() {
        if (runCatching { com.coffeelabs.monitor.brain.ChatVault.locked(this) }.getOrDefault(false)) {
            note = "As senhas estão trancadas pela trava. Abra o Hélio e destranque com a sua digital."
            return
        }
        prompting = true
        AppLock.promptBiometric(
            this, "Senhas do Hélio",
            onOk = {
                prompting = false
                note = "Abrindo…"
                Thread {
                    val r = runCatching { HelioVault.index(this).inDrawer(VaultIndex.SENHAS).sortedBy { VaultIndex.fold(it.name) } }
                    runOnUiThread {
                        items = r.getOrNull()
                        note = r.exceptionOrNull()?.let { "Não consegui abrir as gavetas: ${it.message}" }
                            ?: if (items.isNullOrEmpty()) "A gaveta Senhas está vazia. Abra o Hélio › Gavetas › Senhas e guarde a primeira." else "Escolha a senha. Eu escrevo no campo e volto ao seu teclado."
                    }
                }.start()
            },
            onFail = { why -> prompting = false; note = if (why == AppLock.CANCELED) "Não abri. Toque em \"Abrir com a digital\" para tentar de novo." else "Não abri: $why" },
        )
    }

    private fun choose(item: VaultItem) {
        note = "Abrindo \"${item.name}\"…"
        Thread {
            val s = HelioVault.secretOf(this, item)
            runOnUiThread {
                if (s == null) note = "Não consegui abrir esta senha."
                else { HelioKeys.handoff(s); finish() }
            }
        }.start()
    }

    override fun onStop() {
        super.onStop()
        // saiu da frente: a chave das gavetas sai da memória e a tela fecha
        if (prompting) return
        HelioVault.lock()
        if (!isFinishing) finish()
    }

    @androidx.compose.runtime.Composable
    private fun Sheet(app: String?) {
        val glow = Color(0xFF3D8BFF)
        val light = Color(0xFF9BD1FF)
        val shape = RoundedCornerShape(20.dp)
        val outside = remember { MutableInteractionSource() }
        val inside = remember { MutableInteractionSource() }
        Box(
            Modifier.fillMaxSize().background(Color(0x99000000)).clickable(interactionSource = outside, indication = null) { finish() },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(10.dp).clip(shape).background(Color(0xF0061022)).border(1.dp, glow.copy(alpha = 0.35f), shape)
                    .clickable(interactionSource = inside, indication = null) {}.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Image(painterResource(R.drawable.zs_parado), contentDescription = "Hélio", modifier = Modifier.size(40.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Hélio · Senhas", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(app?.let { "Para: $it" } ?: "Para o campo onde você estava", color = light, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("Fechar", color = light, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable { finish() }.padding(horizontal = 10.dp, vertical = 6.dp))
                }
                // a fala do Hélio, em balão azul
                Text(note, color = Color.White, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF1A4A8F)).padding(horizontal = 14.dp, vertical = 10.dp))
                val list = items
                if (list == null) Text(
                    "🔒 Abrir com a digital", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF1F6FEB)).clickable { ask() }.padding(14.dp),
                ) else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(list, key = { it.id }) { item ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.06f)).border(1.dp, glow.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                                .clickable { choose(item) }.padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text("🔒", fontSize = 16.sp)
                            Text(item.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text("escrever ›", color = light, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}
