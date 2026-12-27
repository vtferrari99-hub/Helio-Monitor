package com.coffeelabs.monitor.ui

import com.coffeelabs.monitor.ui.SettingsMenu.Group
import com.coffeelabs.monitor.ui.SettingsMenu.Item
import com.coffeelabs.monitor.ui.SettingsMenu.Now
import com.coffeelabs.monitor.ui.SettingsMenu.Row
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.10.0: as Configurações em itens (lista → edição de uma função). */
class SettingsMenuTest {

    @Test fun dozeItensEmQuatroGrupos() {
        assertEquals(12, Item.values().size)
        assertEquals(listOf(1, 7, 3, 1), Group.values().map { g -> Item.values().count { it.group == g } })
        val ids = Item.values().map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(Item.FUNDOS, Item.of("fundos"))
        assertEquals(null, Item.of("nada"))
    }

    @Test fun listaComOsTitulosDosGrupos() {
        val rows = SettingsMenu.rows()
        assertEquals(16, rows.size)
        assertEquals(Row.Head(Group.YOU), rows[0])
        assertEquals(Row.Entry(Item.NAME), rows[1])
        assertEquals(Row.Head(Group.LOOK), rows[2])
        // cada grupo aparece uma vez só, antes dos itens dele
        assertEquals(Group.values().toList(), rows.filterIsInstance<Row.Head>().map { it.group })
        assertEquals(Item.values().toList(), rows.filterIsInstance<Row.Entry>().map { it.item })
    }

    @Test fun valorDeAgoraEmbaixoDoNome() {
        val n = Now(
            name = "Ana", balloon = "Multicor", bar = "Grafite", fundosOn = 6, hole = "Gargântua", minimal = "Nenhuma parte ligada",
            anim = "1x · normal", keyOpen = "0,65 s", keyClose = "0,70 s", driveOn = true,
        )
        assertEquals("Ana", SettingsMenu.value(Item.NAME, n))
        assertEquals("Sem nome", SettingsMenu.value(Item.NAME, Now()))
        assertEquals("Sem nome", SettingsMenu.value(Item.NAME, Now(name = "  ")))
        assertEquals("Multicor", SettingsMenu.value(Item.BALLOONS, n))
        assertEquals("Grafite", SettingsMenu.value(Item.BAR, n))
        assertEquals("Embaixo só com o Fold aberto", SettingsMenu.value(Item.PLACE, n))
        assertEquals("Embaixo sempre", SettingsMenu.value(Item.PLACE, n.copy(lowClosed = true)))
        assertEquals("Ligado", SettingsMenu.value(Item.LOOK2, n))
        assertEquals("Desligado", SettingsMenu.value(Item.LOOK2, n.copy(look2 = false)))
        assertEquals("6 na ordem · sem foto", SettingsMenu.value(Item.FUNDOS, n))
        assertEquals("7 na ordem · com a sua foto", SettingsMenu.value(Item.FUNDOS, n.copy(fundosOn = 7, photo = true)))
        assertEquals("Gargântua", SettingsMenu.value(Item.HOLE, n))
        assertEquals("Nenhuma parte ligada", SettingsMenu.value(Item.MINIMAL, n))
        assertEquals("1x · normal", SettingsMenu.value(Item.ANIM, n))
        assertEquals("Cada parte numa velocidade", SettingsMenu.value(Item.ANIM, n.copy(anim = null)))
        assertEquals("Abre em 0,65 s · fecha em 0,70 s", SettingsMenu.value(Item.KEYBOARD, n))
        assertEquals("Conectado", SettingsMenu.value(Item.DRIVE, n))
        assertEquals("Não conectado", SettingsMenu.value(Item.DRIVE, n.copy(driveOn = false)))
        // todo item tem um valor para mostrar
        assertTrue(Item.values().all { SettingsMenu.value(it, n).isNotBlank() })
    }

    @Test fun aberturasNumLugarSo() {
        assertEquals("Ligada · esfera", SettingsMenu.value(Item.INTROS, Now()))
        assertEquals("Ligada · buraco negro", SettingsMenu.value(Item.INTROS, Now(longIntro = true)))
        // sem o visual 2.0 a abertura é a do buraco negro
        assertEquals("Ligada · buraco negro", SettingsMenu.value(Item.INTROS, Now(look2 = false)))
        assertEquals("Desligada", SettingsMenu.value(Item.INTROS, Now(intro = false)))
    }

    @Test fun popUpAbreNoUltimoItem() {
        assertEquals(Item.NAME, SettingsMenu.start(null))
        assertEquals(Item.FUNDOS, SettingsMenu.start("fundos"))
        assertEquals(Item.NAME, SettingsMenu.start("item que não existe mais"))
    }
}
