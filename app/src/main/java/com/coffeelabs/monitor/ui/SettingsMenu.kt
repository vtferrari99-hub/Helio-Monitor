package com.coffeelabs.monitor.ui

/**
 * O cardápio das Configurações (2.10.0), sem Android, para dar para testar.
 *
 * A tela deixou de ser uma coluna só que rola: virou uma lista de itens, em quatro grupos, e cada item abre a edição
 * só daquela função. Embaixo do nome de cada item aparece o valor de agora ([value]), para dar para conferir sem abrir.
 */
object SettingsMenu {

    enum class Group(val title: String) {
        YOU("Você"), LOOK("Aparência"), MOTION("Movimento"), ACCOUNT("Conta e cópia"),
    }

    enum class Item(val id: String, val group: Group, val title: String) {
        NAME("nome", Group.YOU, "Seu nome"),
        BALLOONS("baloes", Group.LOOK, "Cor dos balões"),
        BAR("barra", Group.LOOK, "Cor da barra de chats"),
        PLACE("lugar", Group.LOOK, "Lugar do Hélio"),
        LOOK2("visual", Group.LOOK, "Visual 2.0"),
        FUNDOS("fundos", Group.LOOK, "Fundos"),
        HOLE("buraco", Group.LOOK, "Buraco negro"),
        MINIMAL("minimalista", Group.LOOK, "Minimalista"),
        INTROS("aberturas", Group.MOTION, "Aberturas"),
        ANIM("animacoes", Group.MOTION, "Velocidade das animações"),
        KEYBOARD("teclado", Group.MOTION, "Teclado"),
        DRIVE("drive", Group.ACCOUNT, "Conta do Drive");

        companion object {
            fun of(id: String?): Item? = values().firstOrNull { it.id == id }
        }
    }

    /** Uma linha da lista: o título de um grupo ou um item. */
    sealed class Row {
        data class Head(val group: Group) : Row()
        data class Entry(val item: Item) : Row()
    }

    /** A lista na ordem da tela: cada grupo com o título dele em cima. */
    fun rows(): List<Row> {
        val out = ArrayList<Row>()
        var last: Group? = null
        for (i in Item.values()) {
            if (i.group != last) { out += Row.Head(i.group); last = i.group }
            out += Row.Entry(i)
        }
        return out
    }

    /** O que as telas sabem na hora de montar os valores. */
    data class Now(
        val name: String? = null,
        val balloon: String = "", val bar: String = "", val lowClosed: Boolean = false,
        val look2: Boolean = true, val longIntro: Boolean = false, val intro: Boolean = true,
        val fundosOn: Int = 6, val photo: Boolean = false,
        val hole: String = "", val minimal: String = "",
        /** A velocidade de pop-ups, telas e esfera quando as três estão iguais ("1x · normal"); null = cada uma num valor. */
        val anim: String? = null,
        val keyOpen: String = "", val keyClose: String = "",
        val driveOn: Boolean = false,
    )

    fun value(item: Item, n: Now): String = when (item) {
        Item.NAME -> n.name?.takeIf { it.isNotBlank() } ?: "Sem nome"
        Item.BALLOONS -> n.balloon
        Item.BAR -> n.bar
        Item.PLACE -> if (n.lowClosed) "Embaixo sempre" else "Embaixo só com o Fold aberto"
        Item.LOOK2 -> if (n.look2) "Ligado" else "Desligado"
        Item.FUNDOS -> "${n.fundosOn} na ordem · " + if (n.photo) "com a sua foto" else "sem foto"
        Item.HOLE -> n.hole
        Item.MINIMAL -> n.minimal
        Item.INTROS -> when {
            !n.intro -> "Desligada"
            n.look2 && !n.longIntro -> "Ligada · esfera"
            else -> "Ligada · buraco negro"
        }
        Item.ANIM -> n.anim ?: "Cada parte numa velocidade"
        Item.KEYBOARD -> "Abre em ${n.keyOpen} · fecha em ${n.keyClose}"
        Item.DRIVE -> if (n.driveOn) "Conectado" else "Não conectado"
    }

    /** No Fold aberto o pop-up já abre num item: o último usado ou, na primeira vez, o primeiro. */
    fun start(last: String?): Item = Item.of(last) ?: Item.values().first()
}
