package com.coffeelabs.monitor.voice

import android.app.Application
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.coffeelabs.monitor.MonitorViewModel

/**
 * Ponte entre a escuta (serviço) e o cérebro do Hélio (o mesmo da conversa).
 * Com o app aberto ou só minimizado, o pedido vai para a conversa que já existe.
 * Se o app foi fechado de vez, a ponte cria um Hélio "reserva" só para responder; quando você
 * abre o app de novo, o Hélio da tela assume e o reserva é desfeito.
 * Tudo aqui roda na thread principal.
 */
object VoiceBridge {
    @Volatile private var handler: ((String) -> Unit)? = null
    private var spareStore: ViewModelStore? = null

    /** O Hélio que está de pé registra quem responde ao chamado. */
    fun register(h: (String) -> Unit, spare: Boolean) {
        handler = h
        // o Hélio da tela chegou: o reserva (se houver) sai de cena
        if (!spare) spareStore?.let { s -> spareStore = null; s.clear() }
    }

    fun unregister(h: (String) -> Unit) { if (handler === h) handler = null }

    /** Entrega o pedido ouvido depois de "Hélio". */
    fun deliver(app: Application, text: String) {
        val h = handler ?: run {
            // cria o reserva primeiro e só depois guarda a caixa dele (senão o registro do próprio reserva a desfaria)
            val store = ViewModelStore()
            val vm = ViewModelProvider(store, ViewModelProvider.AndroidViewModelFactory.getInstance(app))[MonitorViewModel::class.java]
            vm.becomeSpare()
            spareStore = store
            handler
        }
        h?.invoke(text)
    }
}
