package com.coffeelabs.monitor.guard

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.coffeelabs.monitor.MainActivity

/**
 * Volta do Meta AI depois do registro dos óculos (heliooculos://). Não lê nada do endereço:
 * só traz o Hélio para a frente e fecha. Qualquer outro app que abra esse endereço consegue, no máximo, abrir o Hélio.
 */
class GlassesReturnActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
        finish()
    }
}
