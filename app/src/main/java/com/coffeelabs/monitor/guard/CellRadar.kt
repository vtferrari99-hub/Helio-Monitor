package com.coffeelabs.monitor.guard

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellIdentityNr
import android.telephony.CellSignalStrengthNr
import android.telephony.TelephonyManager
import com.coffeelabs.monitor.data.CellLogic
import com.coffeelabs.monitor.data.CellSeen
import com.coffeelabs.monitor.data.CellTech
import com.coffeelabs.monitor.data.CellView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Torres da operadora que o modem enxerga (1.65.0, card de torre falsa). Só lê o que o Android já sabe:
 * não liga, não manda mensagem e nada sai do celular. A lista não é guardada em arquivo; só a troca de área
 * da torre que atende fica na memória, por 10 minutos, para notar troca esquisita.
 */
object CellRadar {
    private val areas = CellLogic.AreaMemory()
    private val pool = Executors.newSingleThreadExecutor()

    fun allowed(ctx: Context): Boolean = ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun ok(v: Int) = v != CellInfo.UNAVAILABLE
    private fun okL(v: Long) = v != CellInfo.UNAVAILABLE_LONG

    private fun mcc(a: String?, b: String?): String? = if (a.isNullOrBlank() || b.isNullOrBlank()) null else a + b

    private fun of(c: CellInfo): CellSeen? = runCatching {
        when (c) {
            is CellInfoLte -> c.cellIdentity.let { id ->
                CellSeen(CellTech.G4, c.isRegistered, mcc(id.mccString, id.mncString), id.tac.takeIf { ok(it) }, id.ci.toLong().takeIf { ok(id.ci) },
                    c.cellSignalStrength.rsrp.takeIf { ok(it) }, id.operatorAlphaShort?.toString())
            }
            is CellInfoNr -> (c.cellIdentity as CellIdentityNr).let { id ->
                CellSeen(CellTech.G5, c.isRegistered, mcc(id.mccString, id.mncString), id.tac.takeIf { ok(it) }, id.nci.takeIf { okL(it) },
                    (c.cellSignalStrength as? CellSignalStrengthNr)?.ssRsrp?.takeIf { ok(it) }, id.operatorAlphaShort?.toString())
            }
            is CellInfoGsm -> c.cellIdentity.let { id ->
                CellSeen(CellTech.G2, c.isRegistered, mcc(id.mccString, id.mncString), id.lac.takeIf { ok(it) }, id.cid.toLong().takeIf { ok(id.cid) },
                    c.cellSignalStrength.dbm.takeIf { ok(it) }, id.operatorAlphaShort?.toString())
            }
            is CellInfoWcdma -> c.cellIdentity.let { id ->
                CellSeen(CellTech.G3, c.isRegistered, mcc(id.mccString, id.mncString), id.lac.takeIf { ok(it) }, id.cid.toLong().takeIf { ok(id.cid) },
                    c.cellSignalStrength.dbm.takeIf { ok(it) }, id.operatorAlphaShort?.toString())
            }
            else -> CellSeen(CellTech.OTHER, c.isRegistered, null, null, null, null)
        }
    }.getOrNull()

    /** Lê as torres (pede uma leitura nova ao modem e espera até 3 s). Bloqueia: chame fora da tela. Devolve a vista e as trocas de área. */
    @SuppressLint("MissingPermission")
    fun read(ctx: Context): Pair<CellView, Int> {
        val app = ctx.applicationContext
        val tm = app.getSystemService(TelephonyManager::class.java)
        val airplane = runCatching { Settings.Global.getInt(app.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1 }.getOrDefault(false)
        val sim = runCatching { tm?.simState == TelephonyManager.SIM_STATE_READY }.getOrDefault(false)
        val simOp = runCatching { tm?.simOperator }.getOrNull()
        val simName = runCatching { tm?.simOperatorName?.takeIf { it.isNotBlank() } }.getOrNull()
        val roaming = runCatching { tm?.isNetworkRoaming == true }.getOrDefault(false)
        if (tm == null || !allowed(app)) return CellView(false, sim, emptyList(), simOp, simName, roaming, airplane) to 0
        var fresh: List<CellInfo>? = null
        val latch = CountDownLatch(1)
        runCatching {
            tm.requestCellInfoUpdate(pool, object : TelephonyManager.CellInfoCallback() {
                override fun onCellInfo(cellInfo: MutableList<CellInfo>) { fresh = cellInfo.toList(); latch.countDown() }
                override fun onError(errorCode: Int, detail: Throwable?) { latch.countDown() }
            })
            latch.await(3, TimeUnit.SECONDS)
        }
        val list = (fresh ?: runCatching { tm.allCellInfo }.getOrNull()).orEmpty().mapNotNull { of(it) }
        val flips = areas.add(list.firstOrNull { it.serving }?.area, System.currentTimeMillis())
        return CellView(true, sim, list, simOp, simName, roaming, airplane) to flips
    }
}
