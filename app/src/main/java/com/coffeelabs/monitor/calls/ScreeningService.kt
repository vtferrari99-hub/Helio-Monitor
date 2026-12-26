package com.coffeelabs.monitor.calls

import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.Connection
import android.telecom.TelecomManager

/**
 * O Android chama este serviço a cada ligação recebida, antes de o celular tocar.
 * Ele precisa responder rápido (poucos segundos), então só usa dados locais.
 */
class ScreeningService : CallScreeningService() {

    override fun onScreenCall(details: Call.Details) {
        val allow = CallResponse.Builder().build()
        if (details.callDirection != Call.Details.DIRECTION_INCOMING) {
            respondToCall(details, allow)
            return
        }
        val number = details.handle?.schemeSpecificPart
        val hidden = details.handlePresentation != TelecomManager.PRESENTATION_ALLOWED
        val failed = Build.VERSION.SDK_INT >= 30 &&
            details.callerNumberVerificationStatus == Connection.VERIFICATION_STATUS_FAILED

        val decision = try {
            CallStore.decide(this, CallStore.load(this), number, hidden, failed)
        } catch (e: Exception) {
            null // na dúvida, deixa tocar
        }
        if (decision == null) {
            respondToCall(details, allow)
            return
        }
        val response = if (decision.reject) {
            CallResponse.Builder()
                .setDisallowCall(true)
                .setRejectCall(true)
                .setSkipNotification(true)
                .setSkipCallLog(false) // continua no histórico do Telefone
                .build()
        } else {
            CallResponse.Builder().setSilenceCall(true).build()
        }
        respondToCall(details, response)
        CallStore.addLog(
            this,
            BlockEntry(System.currentTimeMillis(), number?.takeIf { it.isNotBlank() } ?: "Oculto", decision.reason, !decision.reject),
        )
    }
}
