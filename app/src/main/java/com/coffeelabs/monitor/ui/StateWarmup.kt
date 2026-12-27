package com.coffeelabs.monitor.ui

import android.content.Context
import com.coffeelabs.monitor.ui.kit.FieldLive
import com.coffeelabs.monitor.ui.kit.HeadingLive
import com.coffeelabs.monitor.ui.kit.HoleLook
import com.coffeelabs.monitor.ui.kit.SceneStyle
import com.coffeelabs.monitor.ui.kit.ThemeSpeed
import com.coffeelabs.monitor.ui.theme.ThemeNow
import com.coffeelabs.monitor.ui.theme.Helio

/**
 * Cria, na linha principal e antes de qualquer tela, os estados de Compose que moram em objetos globais.
 *
 * Um objeto Kotlin só nasce no primeiro uso. Se o primeiro uso de [Helio] (por exemplo) fosse numa linha de fundo
 * (a conferência de bateria lê `Helio.alarm`) enquanto a tela estava sendo montada, o estado nascia "depois da foto"
 * que a tela tirou, e ler ele derrubava o app com "Reading a state that was created after the snapshot was taken".
 * Visto no emulador abrindo a tela do chat. Tocar em todos aqui, no começo do app, fecha essa corrida.
 * 1.87.0: também lê do celular a velocidade da troca de fundo e o jeito do buraco negro.
 */
internal object StateWarmup {
    fun run(ctx: Context) {
        runCatching {
            Helio.alarm; Helio.mood; Helio.joy
            ThemeNow.night; ThemeNow.dusk; ThemeNow.goalDark
            com.coffeelabs.monitor.ui.kit.Look2.on; com.coffeelabs.monitor.ui.kit.Look2.balloons; com.coffeelabs.monitor.ui.kit.Look2.longIntro
            com.coffeelabs.monitor.ui.kit.OrbTrack.home; com.coffeelabs.monitor.ui.kit.OrbTrack.strip; com.coffeelabs.monitor.ui.kit.OrbTrack.flying
            ChatsDrawer.panel; ChatsDrawer.home; SideLook.rail
            ColorLook.balloon; ColorLook.bar; ColorLook.lowClosed; ColorLook.pop; ColorLook.barPop; TalkLow.lift; TalkLow.liftShown; TalkLow.fresh; TalkLow.total; TalkLow.risk; TalkLow.locked; TalkLow.notesOpen; TalkLow.thinking; TalkLow.download; TalkLow.cardTaps; TalkLow.cardAt
            EarthView.warm()
            SceneStyle.space; SceneStyle.rain; SceneStyle.hole; SceneStyle.photo
            com.coffeelabs.monitor.ui.kit.PhotoBack.image; com.coffeelabs.monitor.ui.kit.PhotoBack.has; com.coffeelabs.monitor.ui.kit.PhotoBack.busy; com.coffeelabs.monitor.ui.kit.PhotoBack.failed; com.coffeelabs.monitor.ui.kit.PhotoBack.dimPercent
            GlassBack.image; SettingsNav.last
            FieldLive.level; FieldLive.intensity
            HeadingLive.azimuth
            com.coffeelabs.monitor.ui.theme.LookOrderNow.state
            ChatsDrawer.open; ChatsDrawer.edit
            Unit
        }
        runCatching { com.coffeelabs.monitor.ui.kit.Look2.load(ctx) }
        runCatching { ThemeSpeed.load(ctx) }
        runCatching { HoleLook.load(ctx) }
        runCatching { MinimalLook.load(ctx) }
        runCatching { SideLook.load(ctx) }
        runCatching { ColorLook.load(ctx) }
        runCatching { com.coffeelabs.monitor.ui.kit.AnimSpeed.load(ctx) }
        // 2.10.0: a foto do fundo (antes da ordem, que precisa saber se ela existe)
        runCatching { com.coffeelabs.monitor.ui.kit.PhotoBack.load(ctx) }
        runCatching { com.coffeelabs.monitor.ui.theme.LookOrderNow.load(ctx) }
        // 2.5.0: a lista de lugares do chat Earth
        runCatching { com.coffeelabs.monitor.data.EarthPlaces.load(ctx) }
    }
}
