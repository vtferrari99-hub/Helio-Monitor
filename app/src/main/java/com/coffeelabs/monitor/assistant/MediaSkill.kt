package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook

enum class MediaKey { PLAY, PAUSE, NEXT, PREV }

/** Um app de música que aceita "tocar <busca>" vindo de outro app. */
data class Player(val pkg: String, val label: String)

/** O que a conversa pode pedir aos apps de música. Tudo acontece no celular: nada passa pela internet do Hélio. */
class MediaAccess(
    /** Apps instalados com a porta "tocar por busca" aberta. */
    val players: () -> List<Player>,
    /** Pede ao app para procurar e tocar. true = o app abriu com o pedido. */
    val play: (pkg: String, query: String) -> Boolean,
    /** Botão de mídia do sistema (pausar, próxima…): vale para o player que estiver tocando. */
    val key: (MediaKey) -> Boolean,
    /** Tem música tocando agora? */
    val playing: () -> Boolean,
    /**
     * 1.60.0: liga (true) ou desliga (false) a notificação de música do Hélio. Devolve se o Hélio tem o Acesso a
     * notificações (sem ele a notificação não sabe o que toca). Nulo = esta versão não tem a notificação.
     */
    val bar: ((Boolean) -> Boolean)? = null,
)

/**
 * Música por comando, usando as portas que os apps já deixam abertas:
 * - "tocar música Evidências", "toca a playlist treino no spotify", "ouvir Legião Urbana no spotify":
 *   porta "tocar por busca" do app (sem login, sem internet do Hélio).
 * - "pausar a música", "continuar a música", "próxima música", "música anterior": botões de mídia do sistema.
 * - "aumentar volume" / "volume 60" já são do ControlSkill.
 * - "mudar para o aparelho X": o Spotify não tem porta para isso; fica para o Hélio Toque.
 * - 1.60.0: "ligar notificação de música" / "desligar notificação de música": a notificação com ⏮ ⏯ ⏭ e volume.
 */
object MediaSkill {
    const val SPOTIFY = "com.spotify.music"

    private const val Z = "^(?:h[eé]lio )?"
    private const val KIND = "(?:musicas?|faixa|playlist|album|artista|banda|podcast)"
    /** "tocar a música X", "toca playlist X no spotify" */
    private val playKind = Regex("$Z(?:tocar|toca|toque|ouvir|ouve|escutar|escuta|reproduzir|reproduz|reproduza|colocar|coloca|coloque|botar|bota|poe) (?:a |o |uma |um |as |os )?$KIND (?:d[aeo]s? )?(.+)$")
    /** "tocar X no spotify" (sem dizer "música": precisa do nome do app) */
    private val playOn = Regex("$Z(?:tocar|toca|ouvir|ouve|escutar|escuta|reproduzir|reproduz|colocar|coloca|botar|bota|poe) (.+) (?:no|na|pelo|pela) (.+)$")
    private val onApp = Regex("^(.+) (?:no|na|pelo|pela) (.+)$")
    private const val WHAT = "(?:musica|som|faixa|spotify|podcast|reproducao|player)"
    private val pauseRx = Regex("$Z(?:(?:pausar|pausa|pause|parar|para|pare) (?:a |o )?$WHAT|pausar|pause)$")
    private val resumeRx = Regex("$Z(?:(?:continuar|continua|continue|retomar|retoma|retome|despausar|despausa|tocar|toca|voltar a tocar|volta a tocar) (?:a |o )?$WHAT|dar play|da play|play)$")
    private val nextRx = Regex("$Z(?:proxima (?:musica|faixa)|(?:pular|pula|pule|passar|passa|passe|avancar|avanca|avance|trocar|troca|troque|mudar|muda|mude) (?:a |de |essa |esta |para a proxima )?(?:musica|faixa)|(?:pular|pula|pule) essa)$")
    private val prevRx = Regex("$Z(?:(?:musica|faixa) anterior|(?:voltar|volta|volte) (?:a |uma |para a )?(?:musica|faixa)(?: anterior)?)$")
    /** "mudar para o aparelho X", "tocar na caixa da sala", "trocar a saída de som" */
    private val deviceRx = Regex("$Z(?:mudar|muda|mude|trocar|troca|troque|passar|passa|passe|transferir|transfere|tocar|toca|ouvir|conectar|conecta) (?:(?:a |o |de )?(?:musica|som|saida(?: de som)?) )?(?:(?:para|pro|pra|no|na|de) (?:o |a )?)?(?:aparelho|dispositivo|caixa de som|caixa|caixinha|tv|televisao|alexa|echo|speaker|soundbar)\\b.*$")

    /** "notificação de música", "ligar a notificação da música", "mostrar notificação de música" */
    private val barOnRx = Regex("$Z(?:(?:ligar|liga|ligue|ativar|ativa|ative|mostrar|mostra|mostre|voltar|volta|quero|criar|cria|crie|colocar|coloca|coloque) (?:a )?)?notificac(?:ao|oes) (?:de|da|das) musicas?$")
    /** "desligar notificação de música", "tirar a notificação da música" */
    private val barOffRx = Regex("$Z(?:desligar|desliga|desligue|desativar|desativa|desative|tirar|tira|tire|esconder|esconde|esconda|remover|remove|remova|apagar|apaga|apague|sumir com|some com) (?:a )?notificac(?:ao|oes) (?:de|da|das) musicas?$")

    /** É um pedido para ligar ou desligar a notificação de música? (rota própria, antes de quem entende "notificação") */
    fun isBar(raw: String): Boolean = ChatBook.norm(raw).let { barOnRx.matches(it) || barOffRx.matches(it) }

    private fun label(p: Player) = p.label.ifBlank { p.pkg }

    /** Escolhe o app: o que você falou; senão o Spotify; senão o primeiro que aceita o comando. */
    private fun pick(players: List<Player>, spoken: String?): Player? {
        if (spoken != null) {
            val s = spoken.trim()
            if (s.length < 3) return null
            return players.firstOrNull { ChatBook.norm(it.label) == s }
                ?: players.firstOrNull { ChatBook.norm(it.label).split(' ').contains(s) || (s.length >= 5 && (ChatBook.norm(it.label).contains(s) || it.pkg.contains(s.replace(" ", "")))) }
        }
        return players.firstOrNull { it.pkg == SPOTIFY } ?: players.firstOrNull()
    }

    fun answer(raw: String, m: MediaAccess?): Reply? {
        val q = ChatBook.norm(raw)
        if (q.isEmpty() || raw.length > 160) return null
        val off = barOffRx.matches(q)
        if (off || barOnRx.matches(q)) {
            val bar = m?.bar ?: return Reply("Nesta versão eu não tenho a notificação de música.", failed = true)
            val granted = runCatching { bar(!off) }.getOrDefault(false)
            return when {
                off -> Reply("Desliguei a notificação de música. Para ela voltar, é só dizer \"ligar notificação de música\".")
                granted -> Reply(
                    "Pronto: com música no celular, a notificação de música do Hélio aparece na barra com o nome dela, ⏮ ⏯ ⏭ e o volume. " +
                        "Na tela de bloqueio ela também funciona, só para a música. Falar comigo continua pedindo o celular destravado."
                )
                else -> Reply(
                    "Liguei a notificação de música, mas o Android só conta o que está tocando para quem tem o Acesso a notificações. " +
                        "Ligue o acesso do Hélio (o mesmo da aba Notificações) e ela aparece."
                )
            }
        }
        if (deviceRx.matches(q)) return Reply(
            "Trocar o aparelho de som eu ainda não faço. O Spotify não tem uma porta para isso, então vai ser pelo Hélio Toque, numa próxima versão.",
            null,
            m?.players?.invoke()?.firstOrNull { it.pkg == SPOTIFY }?.let { listOf(ChatAction("Abrir ${label(it)}", ChatAction.Kind.OPEN_APP, pkg = it.pkg)) } ?: emptyList(),
        )
        when {
            pauseRx.matches(q) -> return key(m, MediaKey.PAUSE, "Pausei. ✓", needsPlaying = true)
            resumeRx.matches(q) -> return key(m, MediaKey.PLAY, "Tocando de novo. ✓")
            nextRx.matches(q) -> return key(m, MediaKey.NEXT, "Próxima. ✓")
            prevRx.matches(q) -> return key(m, MediaKey.PREV, "Voltei uma. ✓")
        }
        // "tocar música X [no app]" ou "tocar X no app"
        var query: String
        var app: String? = null
        val k = playKind.find(q)
        if (k != null) {
            query = k.groupValues[1]
            onApp.find(query)?.let { o -> query = o.groupValues[1]; app = o.groupValues[2] }
        } else {
            val o = playOn.find(q) ?: return null
            query = o.groupValues[1]; app = o.groupValues[2]
        }
        query = query.trim()
        if (query.length < 2) return null
        if (m == null) return if (k != null) Reply("Nesta versão eu não consigo falar com os apps de música.", failed = true) else null
        val players = runCatching { m.players() }.getOrDefault(emptyList())
        var chosen = pick(players, app)
        if (chosen == null && app != null) {
            // "tocar X no <algo que não é app de música>": sem a palavra "música" não é comigo ("coloca o brilho no máximo")
            if (k == null) return null
            // o "no …" fazia parte do nome da música ("música Garota no Rio")
            query = "$query no $app"; chosen = pick(players, null)
        }
        val player = chosen ?: return Reply("Não achei um app de música que aceite esse comando. Com o Spotify instalado eu peço a música direto para ele.", failed = true)
        val wanted = query
        return if (runCatching { m.play(player.pkg, wanted) }.getOrDefault(false))
            Reply("Pedi \"$wanted\" ao ${label(player)}. Se ele abrir só a busca, toque no primeiro resultado.")
        else Reply("O ${label(player)} não aceitou o pedido agora. Abra o app uma vez e tente de novo.", null, listOf(ChatAction("Abrir ${label(player)}", ChatAction.Kind.OPEN_APP, pkg = player.pkg)), failed = true)
    }

    private fun key(m: MediaAccess?, k: MediaKey, ok: String, needsPlaying: Boolean = false): Reply {
        if (m == null) return Reply("Nesta versão eu não consigo falar com os apps de música.", failed = true)
        if (needsPlaying && !runCatching { m.playing() }.getOrDefault(true)) return Reply("Não tem nada tocando agora.")
        return if (runCatching { m.key(k) }.getOrDefault(false)) Reply(ok) else Reply("O Android não deixou enviar o comando de mídia agora.", failed = true)
    }
}
