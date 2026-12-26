package com.coffeelabs.monitor.data

import android.content.Context
import android.content.pm.PackageManager

data class Change(val key: String, val severity: Severity, val title: String, val message: String)

/**
 * Guarda o último estado de segurança conhecido e devolve o que mudou desde então
 * (novos apps, acessibilidade, administradores, leitores de notificação, sobreposição,
 * instaladores de apps, certificados, depuração USB e permissões espiãs novas).
 */
class Baseline(context: Context) {
    private val prefs = context.getSharedPreferences("baseline", Context.MODE_PRIVATE)
    private val pm: PackageManager = context.packageManager
    private val selfPkg = context.packageName

    @Suppress("DEPRECATION")
    private fun label(pkg: String): String = try {
        pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString()
    } catch (e: Exception) {
        pkg
    }

    private fun stored(key: String): Set<String> =
        prefs.getStringSet(key, emptySet())?.toSet() ?: emptySet()

    fun diffAndSave(cur: SecurityState): List<Change> {
        val out = mutableListOf<Change>()
        if (prefs.getBoolean("init", false)) {
            (cur.accessibility - stored("acc")).filter { !it.startsWith(selfPkg) }.forEach {
                out += Change(
                    "acc:$it", Severity.HIGH, "Novo serviço de acessibilidade",
                    "${label(it)} agora pode ler a tela e tocar por você. Foi você que ativou?"
                )
            }
            (cur.admins - stored("adm")).filter { it != selfPkg }.forEach {
                out += Change(
                    "adm:$it", Severity.HIGH, "Novo administrador do dispositivo",
                    "${label(it)} ganhou poderes de administrador."
                )
            }
            (cur.listeners - stored("lis")).forEach {
                out += Change(
                    "lis:$it", Severity.MEDIUM, "Novo acesso às notificações",
                    "${label(it)} agora lê suas notificações."
                )
            }
            (cur.packages - stored("pkgs")).forEach {
                out += Change("install:$it", Severity.INFO, "App instalado", "${label(it)} ($it)")
            }
            (stored("pkgs") - cur.packages).forEach {
                out += Change("remove:$it", Severity.INFO, "App removido", it)
            }
        }
        // Itens novos da versão 2. Na primeira vez só guardamos, para não avisar
        // sobre coisas que já existiam antes desta atualização do Monitor Hub.
        if (prefs.getBoolean("init2", false)) {
            val newApps = cur.packages - stored("pkgs")
            (cur.overlays - stored("ovl")).forEach {
                out += Change(
                    "ovl:$it", Severity.MEDIUM, "App pode sobrepor a tela",
                    "${label(it)} agora pode desenhar por cima de outros apps (usado em telas falsas de banco). Foi você que permitiu?"
                )
            }
            (cur.installers - stored("inst")).forEach {
                out += Change(
                    "inst:$it", Severity.MEDIUM, "App pode instalar outros apps",
                    "${label(it)} ganhou \"Instalar apps desconhecidos\". Se não foi você, desligue."
                )
            }
            (cur.certs - stored("cert")).forEach {
                out += Change(
                    "cert:$it", Severity.HIGH, "Certificado novo instalado",
                    "Um certificado de segurança foi instalado. Com ele, alguém pode ver o que você acessa. Abra Segurança para conferir."
                )
            }
            if (cur.adb && !prefs.getBoolean("adb", false)) {
                out += Change("adb", Severity.MEDIUM, "Depuração USB ligada", "Um computador conectado pode controlar o celular. Desligue quando não usar.")
            }
            // permissões espiãs novas, agrupadas por app (apps recém-instalados já geram aviso próprio)
            (cur.spyGrants - stored("spy"))
                .map { it.substringBefore('|') to it.substringAfter('|') }
                .filter { it.first !in newApps }
                .groupBy({ it.first }, { it.second })
                .forEach { (pkg, perms) ->
                    val names = perms.mapNotNull { PermCatalog.SENSITIVE[it] }.distinct()
                    val strong = perms.any { it.contains("SMS") || it.contains("CALL_LOG") || it.contains("BACKGROUND_LOCATION") }
                    out += Change(
                        "spy:$pkg:${perms.sorted().joinToString(",")}",
                        if (strong) Severity.MEDIUM else Severity.LOW,
                        "Permissão nova: ${label(pkg)}",
                        "${label(pkg)} ganhou acesso a ${names.joinToString()}."
                    )
                }
        }
        prefs.edit()
            .putBoolean("init", true)
            .putStringSet("acc", cur.accessibility)
            .putStringSet("adm", cur.admins)
            .putStringSet("lis", cur.listeners)
            .putStringSet("pkgs", cur.packages)
            .putBoolean("init2", true)
            .putStringSet("ovl", cur.overlays)
            .putStringSet("inst", cur.installers)
            .putStringSet("cert", cur.certs)
            .putStringSet("spy", cur.spyGrants)
            .putBoolean("adb", cur.adb)
            .apply()
        return out
    }
}
