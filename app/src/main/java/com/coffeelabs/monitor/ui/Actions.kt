package com.coffeelabs.monitor.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.storage.StorageManager
import android.provider.Settings
import android.widget.Toast
import com.coffeelabs.monitor.data.FixAction

/** Atalhos para telas do sistema, com fallback quando o fabricante não tem a tela. */
object Actions {

    fun open(ctx: Context, intent: Intent, fallback: Intent? = null) {
        try {
            ctx.startActivity(com.coffeelabs.monitor.guard.LinkOut.out(ctx, intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            try {
                ctx.startActivity(
                    (fallback ?: Intent(Settings.ACTION_SETTINGS)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                if (fallback == null) {
                    Toast.makeText(ctx, "Tela não disponível neste aparelho; abri as Configurações.", Toast.LENGTH_LONG).show()
                }
            } catch (e2: Exception) {
                Toast.makeText(ctx, "Não foi possível abrir essa tela.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun pkgUri(pkg: String): Uri = Uri.fromParts("package", pkg, null)

    fun appDetails(ctx: Context, pkg: String) =
        open(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri(pkg)))

    /**
     * Tela de permissões do app. A tela direta é só para apps do sistema,
     * então abrimos as informações do app (lá tem "Permissões").
     */
    fun appPermissions(ctx: Context, pkg: String) {
        Toast.makeText(ctx, "Toque em Permissões para ligar ou desligar", Toast.LENGTH_SHORT).show()
        appDetails(ctx, pkg)
    }

    /** Informações do app, para chegar em Bateria → Restrito. */
    fun appBattery(ctx: Context, pkg: String) {
        Toast.makeText(ctx, "Toque em Bateria → Restrito", Toast.LENGTH_SHORT).show()
        appDetails(ctx, pkg)
    }

    /** Pede para o Monitor Hub rodar livre em segundo plano (os avisos não atrasam). */
    @android.annotation.SuppressLint("BatteryLife")
    fun ignoreBatteryOptimizations(ctx: Context) = open(
        ctx,
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri(ctx.packageName)),
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
    )

    /** Informações do app, para chegar em Armazenamento → Limpar cache. */
    fun appStorage(ctx: Context, pkg: String) {
        Toast.makeText(ctx, "Toque em Armazenamento → Limpar cache", Toast.LENGTH_SHORT).show()
        appDetails(ctx, pkg)
    }

    fun uninstall(ctx: Context, pkg: String) =
        open(ctx, Intent(Intent.ACTION_DELETE, pkgUri(pkg)), Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri(pkg)))

    fun usageAccess(ctx: Context) = open(ctx, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))

    fun notificationSettings(ctx: Context) = open(
        ctx,
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
    )

    fun requestBatteryExemption(ctx: Context) = open(
        ctx,
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri(ctx.packageName)),
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    )

    fun systemUpdate(ctx: Context) = open(
        ctx,
        Intent("android.settings.SYSTEM_UPDATE_SETTINGS"),
        Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)
    )

    fun manageStorage(ctx: Context) = open(ctx, Intent(StorageManager.ACTION_MANAGE_STORAGE), Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))

    fun forFix(ctx: Context, action: FixAction, pkg: String?) {
        when (action) {
            FixAction.APP_DETAILS -> pkg?.let { appDetails(ctx, if (it == "self") ctx.packageName else it) }
            FixAction.UNINSTALL -> pkg?.let { uninstall(ctx, it) }
            FixAction.ACCESSIBILITY -> open(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            FixAction.NOTIFICATION_LISTENERS -> open(ctx, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            FixAction.SECURITY -> open(ctx, Intent(Settings.ACTION_SECURITY_SETTINGS))
            FixAction.DEVELOPER -> open(ctx, Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
            FixAction.OVERLAY -> open(
                ctx,
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg?.let { pkgUri(it) }),
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
            )
            FixAction.SYSTEM_UPDATE -> systemUpdate(ctx)
            FixAction.VPN -> open(ctx, Intent(Settings.ACTION_VPN_SETTINGS))
            FixAction.USAGE_ACCESS -> usageAccess(ctx)
            FixAction.CERTS -> open(
                ctx,
                Intent("com.android.settings.TRUSTED_CREDENTIALS_USER"),
                Intent(Settings.ACTION_SECURITY_SETTINGS)
            )
            FixAction.INSTALL_SOURCES -> open(
                ctx,
                if (pkg != null) Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkgUri(pkg)) else Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES),
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
            )
            FixAction.INTERNET_PANEL -> open(
                ctx,
                Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY),
                Intent(Settings.ACTION_WIRELESS_SETTINGS),
            )
            FixAction.WIFI_PANEL -> open(ctx, Intent(Settings.Panel.ACTION_WIFI), Intent(Settings.ACTION_WIFI_SETTINGS))
            FixAction.NFC_PANEL -> open(ctx, Intent(Settings.Panel.ACTION_NFC), Intent(Settings.ACTION_NFC_SETTINGS))
            FixAction.AIRPLANE -> open(ctx, Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS))
            // direto no botão do Hélio, sem procurar
            FixAction.WRITE_SETTINGS -> open(
                ctx, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}")),
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS),
            )
            FixAction.DND_ACCESS -> open(ctx, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            FixAction.INSTALL_FROM_HELIO -> open(
                ctx, Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")),
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES),
            )
            FixAction.BLUETOOTH_SETTINGS -> open(ctx, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            // pop-up do próprio Android ("Um app quer ligar/desligar o Bluetooth"), igual ao painel do Wi-Fi
            FixAction.BT_ENABLE -> open(ctx, Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE), Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            FixAction.BT_DISABLE -> open(ctx, Intent("android.bluetooth.adapter.action.REQUEST_DISABLE"), Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            // escuta "Hélio": bateria sem restrição para o Android não congelar o Hélio em segundo plano
            FixAction.BATTERY_FREE -> requestBatteryExemption(ctx)
            // modo discreto: o nome do aparelho fica em "Sobre o telefone" (o primeiro item da tela é o nome, com "Editar")
            FixAction.DEVICE_NAME -> open(ctx, Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
            // "Redes móveis": na One UI o "Permitir serviço 2G" fica nessa tela
            FixAction.MOBILE_NETWORK -> open(ctx, Intent(Settings.ACTION_DATA_ROAMING_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS))
            FixAction.NONE -> Unit
        }
    }

    /** Atalhos de otimização mostrados na aba Otimizar. */
    data class Shortcut(val title: String, val subtitle: String, val launch: (Context) -> Unit)

    val shortcuts: List<Shortcut> = listOf(
        Shortcut("Gerenciar armazenamento", "Ferramenta do sistema para liberar espaço") { manageStorage(it) },
        Shortcut("Uso de bateria por app", "Quem mais gastou desde a última carga") {
            open(it, Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
        },
        Shortcut("Economia de bateria", "Ativar ou agendar o modo economia") {
            open(it, Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
        },
        Shortcut("Uso de dados", "Limites e economia de dados móveis") {
            open(it, Intent(Settings.ACTION_DATA_USAGE_SETTINGS))
        },
        Shortcut("Privacidade e permissões", "Revisar câmera, microfone, localização") {
            open(it, Intent(Settings.ACTION_PRIVACY_SETTINGS))
        },
        Shortcut("Acessibilidade", "Ver serviços com controle da tela") {
            open(it, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        },
        Shortcut("Acesso a notificações", "Apps que leem suas notificações") {
            open(it, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        },
        Shortcut("Apps padrão", "Navegador, SMS, telefone") {
            open(it, Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        },
        Shortcut("Opções do desenvolvedor", "Desligar depuração USB quando não usar") {
            open(it, Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        },
        Shortcut("Atualização do sistema", "Procurar patch de segurança novo") { systemUpdate(it) },
    )
}
