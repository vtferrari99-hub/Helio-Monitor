package com.coffeelabs.monitor.store

/**
 * Plano do backup das Gavetas no Drive. Lógica pura (sem Android e sem rede), para dar para testar.
 *
 * O que fica na pasta escondida do Hélio no Drive (nomes sem nada seu: só o nome aleatório do arquivo cifrado):
 *  - [KEY]   = a chave mestra das gavetas, fechada com a SENHA DO BACKUP (sem a senha, não abre);
 *  - [INDEX] = o índice (nomes, gavetas), já cifrado com a chave mestra;
 *  - "helio-cofre-b-<aleatório>" = cada arquivo, exatamente como está no celular (já cifrado);
 *  - "helio-cofre-m-<aleatório>" = a miniatura cifrada dele.
 * O Google só vê arquivos ilegíveis e o tamanho de cada um.
 */
object VaultBackupPlan {
    const val PREFIX = "helio-cofre-"
    const val KEY = "helio-cofre-chave"
    const val INDEX = "helio-cofre-indice"
    private const val BLOB = "helio-cofre-b-"
    private const val THUMB = "helio-cofre-m-"

    fun blobName(blob: String) = BLOB + blob
    fun thumbName(blob: String) = THUMB + blob

    data class Remote(val id: String, val name: String, val created: String, val size: Long)

    /** Um arquivo para subir: o nome no Drive, o nome aleatório no celular e se é a miniatura. */
    data class Up(val remote: String, val blob: String, val thumb: Boolean)

    data class Plan(val upload: List<Up>, val needKey: Boolean, val needIndex: Boolean)

    /** Arquivo do cofre no Drive que vale (nome conhecido e nome aleatório válido)? */
    fun ours(name: String): Boolean = name == KEY || name == INDEX ||
        (name.startsWith(BLOB) && VaultIndex.validBlob(name.removePrefix(BLOB))) ||
        (name.startsWith(THUMB) && VaultIndex.validBlob(name.removePrefix(THUMB)))

    /**
     * O que falta subir. [keyChanged] = a senha do backup mudou desde a última chave enviada.
     * [indexChanged] = o índice mudou desde o último envio.
     */
    fun plan(index: VaultIndex, remote: List<Remote>, keyChanged: Boolean, indexChanged: Boolean): Plan {
        val have = remote.map { it.name }.toSet()
        val up = ArrayList<Up>()
        for (it in index.items.sortedBy { it.size }) { // os pequenos primeiro: muita coisa fica segura logo
            if (blobName(it.blob) !in have) up += Up(blobName(it.blob), it.blob, false)
            if (it.hasThumb && thumbName(it.blob) !in have) up += Up(thumbName(it.blob), it.blob, true)
        }
        return Plan(up, needKey = keyChanged || KEY !in have, needIndex = indexChanged || INDEX !in have || up.isNotEmpty())
    }

    /**
     * O que apagar do Drive depois que a chave e o índice novos subiram: cópias antigas da chave e do índice,
     * arquivos que você apagou das gavetas e cópias repetidas. Nunca apaga o que não é do cofre.
     */
    fun leftovers(index: VaultIndex, remote: List<Remote>): List<Remote> {
        val keep = HashSet<String>()
        index.items.forEach { keep += blobName(it.blob); if (it.hasThumb) keep += thumbName(it.blob) }
        val out = ArrayList<Remote>()
        remote.filter { ours(it.name) }.groupBy { it.name }.forEach { (name, copies) ->
            val newestFirst = copies.sortedByDescending { it.created }
            when {
                name == KEY || name == INDEX -> out += newestFirst.drop(1)
                name in keep -> out += newestFirst.drop(1)
                else -> out += copies
            }
        }
        return out
    }

    /** Tamanho de cada parte do envio (múltiplo de 256 KB, como o Drive pede). */
    const val CHUNK = 16L * 1024 * 1024

    /** Depois de "308" do Drive: de onde continuar. "bytes=0-1048575" → 1048576; sem cabeçalho → 0 (nada chegou). */
    fun nextOffset(range: String?): Long {
        val end = range?.trim()?.removePrefix("bytes=")?.substringAfter('-', "")?.toLongOrNull() ?: return 0L
        return end + 1
    }

    /** Cabeçalho Content-Range de uma parte. */
    fun contentRange(start: Long, len: Long, total: Long): String = if (len == 0L) "bytes */$total" else "bytes $start-${start + len - 1}/$total"

    /** Para restaurar: a chave e o índice mais novos, e onde está cada arquivo. */
    class Restore(val key: Remote?, val index: Remote?, private val byName: Map<String, Remote>) {
        fun blob(blob: String): Remote? = byName[blobName(blob)]
        fun thumb(blob: String): Remote? = byName[thumbName(blob)]
    }

    fun restore(remote: List<Remote>): Restore {
        val mine = remote.filter { ours(it.name) }
        val newest = mine.groupBy { it.name }.mapValues { (_, l) -> l.maxByOrNull { it.created }!! }
        return Restore(newest[KEY], newest[INDEX], newest)
    }
}
