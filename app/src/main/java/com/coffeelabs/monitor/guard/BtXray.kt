package com.coffeelabs.monitor.guard

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import com.coffeelabs.monitor.data.GattChar
import com.coffeelabs.monitor.data.GattLogic
import com.coffeelabs.monitor.data.GattService
import com.coffeelabs.monitor.data.XrayReport
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Raio-X de um aparelho Bluetooth SEU: conecta só em aparelho já pareado com este celular, lista os serviços que ele
 * oferece e lê o que ele diz de si (fabricante, modelo, versão, bateria). Não escreve nada no aparelho, não muda
 * configuração e desconecta ao terminar. Em aparelho desconhecido o Hélio não conecta nunca.
 */
object BtXray {
    private const val TIMEOUT_MS = 12_000L

    /** Bloqueia até terminar ou estourar o tempo (chame fora da tela). */
    @SuppressLint("MissingPermission")
    fun scan(ctx: Context, addr: String, name: String): XrayReport {
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: return XrayReport(name, addr, emptyList(), "este celular não tem Bluetooth")
        if (runCatching { adapter.isEnabled }.getOrDefault(false).not()) return XrayReport(name, addr, emptyList(), "o Bluetooth está desligado")
        val bonded = runCatching { adapter.bondedDevices }.getOrNull().orEmpty()
        val device = bonded.firstOrNull { it.address.equals(addr, true) } ?: return XrayReport(name, addr, emptyList(), "esse aparelho não está pareado com este celular")

        val done = CountDownLatch(1)
        val values = ConcurrentHashMap<String, ByteArray>()
        val toRead = ConcurrentLinkedQueue<BluetoothGattCharacteristic>()
        var services: List<GattService> = emptyList()
        var found = false
        var problem: String? = null

        fun key(c: BluetoothGattCharacteristic) = "${c.service?.uuid}/${c.uuid}"
        fun next(g: BluetoothGatt) {
            while (true) {
                val c = toRead.poll() ?: run { runCatching { g.disconnect() }; done.countDown(); return }
                if (runCatching { g.readCharacteristic(c) }.getOrDefault(false)) return
            }
        }
        fun snapshot(g: BluetoothGatt) = g.services.orEmpty().map { s ->
            GattService(s.uuid.toString(), s.characteristics.orEmpty().map { c -> GattChar(c.uuid.toString(), c.properties, values[key(c)]) })
        }

        val cb = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                when {
                    newState == BluetoothProfile.STATE_CONNECTED -> if (!runCatching { g.discoverServices() }.getOrDefault(false)) { problem = "conectou, mas não deixou listar os serviços"; done.countDown() }
                    newState == BluetoothProfile.STATE_DISCONNECTED -> { if (!found && problem == null) problem = "não aceitou a conexão por Bluetooth LE (código $status)"; done.countDown() }
                }
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                found = true
                services = snapshot(g)
                g.services.orEmpty().flatMap { it.characteristics.orEmpty() }
                    .filter { c -> GattLogic.short(c.uuid.toString()) in GattLogic.WANTED && c.properties and GattLogic.READ != 0 }
                    .forEach { toRead.add(it) }
                next(g)
            }

            // Android 13+: o valor vem junto
            override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) values[key(c)] = value
                services = snapshot(g)
                next(g)
            }

            // Android 12 e anteriores: o valor fica na própria característica
            @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
            override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) c.value?.let { values[key(c)] = it }
                services = snapshot(g)
                next(g)
            }
        }
        val gatt = runCatching { device.connectGatt(ctx.applicationContext, false, cb, BluetoothDevice.TRANSPORT_LE) }.getOrNull()
            ?: return XrayReport(name, addr, emptyList(), "o Android não deixou conectar agora")
        val finished = try { done.await(TIMEOUT_MS, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); false }
        runCatching { gatt.disconnect() }
        runCatching { gatt.close() }
        val why = when {
            problem != null -> problem
            !finished && !found -> "não respondeu por Bluetooth LE em 12 segundos (muitos fones e caixas de som só falam o Bluetooth clássico, que não tem essa lista)"
            !finished -> "parou de responder no meio da leitura (mostro o que deu tempo)"
            else -> null
        }
        return XrayReport(name, addr, services, why)
    }
}
