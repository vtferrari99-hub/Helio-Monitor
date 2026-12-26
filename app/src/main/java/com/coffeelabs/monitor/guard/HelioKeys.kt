package com.coffeelabs.monitor.guard

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.coffeelabs.monitor.R
import com.coffeelabs.monitor.data.KeysLogic

/**
 * Teclado de senhas do Hélio (1.68.0): o Hélio fora do app, só para senhas.
 * Você usa o teclado de sempre; no campo de senha, troca para este pelo botão de teclado. Ele mostra o Hélio guiando,
 * abre a gaveta Senhas com a digital ([SecretPickActivity]) e escreve a senha escolhida direto no campo, sem passar pela
 * área de transferência. Depois volta sozinho para o seu teclado.
 *
 * Ele NÃO tem teclas: não lê, não registra e não guarda nada do que você digita. Não fala com a internet.
 */
class HelioKeys : InputMethodService() {

    companion object {
        @Volatile private var target: KeysLogic.Target? = null
        @Volatile private var pending: String? = null

        /** A tela das senhas chama aqui com a senha escolhida (só na memória, por até 30 s). */
        internal fun handoff(secret: String) { pending = secret }

        internal fun clear() { pending = null; target = null }

        /** O teclado do Hélio está ativado nas configurações do Android? */
        fun enabled(ctx: android.content.Context): Boolean = runCatching {
            ctx.getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.packageName == ctx.packageName }
        }.getOrDefault(false)
    }

    private val main = Handler(Looper.getMainLooper())
    private var guide: TextView? = null
    private var sub: TextView? = null
    private var pick: TextView? = null

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun pill(text: String, strong: Boolean, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (strong) 16f else 14f)
        if (strong) setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(if (strong) 14 else 10), dp(16), dp(if (strong) 14 else 10))
        background = GradientDrawable().apply {
            cornerRadius = dp(24).toFloat()
            setColor(if (strong) 0xFF1F6FEB.toInt() else 0x22FFFFFF)
            setStroke(dp(1), if (strong) 0xFF7DB8FF.toInt() else 0x553D8BFF)
        }
        isClickable = true
        setOnClickListener { onClick() }
    }

    override fun onCreateInputView(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(14))
            background = GradientDrawable().apply {
                // o mesmo vidro escuro das janelas do Hélio (gavetas, senha aberta)
                cornerRadii = floatArrayOf(dp(20).toFloat(), dp(20).toFloat(), dp(20).toFloat(), dp(20).toFloat(), 0f, 0f, 0f, 0f)
                setColor(0xF0061022.toInt())
                setStroke(dp(1), 0x593D8BFF)
            }
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(ImageView(this).apply { setImageResource(R.drawable.zs_parado); contentDescription = "Hélio" }, LinearLayout.LayoutParams(dp(40), dp(40)))
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, dp(8), 0) }
        titles.addView(TextView(this).apply { text = "Hélio · Senhas"; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); setTypeface(typeface, Typeface.BOLD) })
        sub = TextView(this).apply { setTextColor(0xFF9BD1FF.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); maxLines = 1 }
        titles.addView(sub)
        head.addView(titles, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(pill("⌨ Meu teclado", false) { switchBack() })
        root.addView(head)
        // a fala do Hélio, em balão azul, como na conversa
        guide = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(0xFF1A4A8F.toInt()) }
        }
        root.addView(guide, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        pick = pill("🔒 Escolher senha", true) { openPicker() }
        root.addView(pick, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        root.addView(TextView(this).apply {
            text = "Eu não leio nem guardo o que você digita. Só escrevo a senha que você escolher."
            setTextColor(0xFF9BD1FF.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        return root
    }

    private fun appLabel(pkg: String?): String? = pkg?.let { p ->
        runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString() }.getOrNull()
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val now = System.currentTimeMillis()
        val secret = pending
        // voltou da gaveta com a senha: escreve só no mesmo app e campo, e volta ao seu teclado
        if (secret != null && KeysLogic.fits(target, info.packageName, info.fieldId, now)) {
            val ok = currentInputConnection?.commitText(secret, 1) == true
            clear()
            guide?.text = if (ok) "Pronto ✓ Escrevi a senha no campo. Voltando ao seu teclado…" else "Não consegui escrever neste campo. Toque nele e tente de novo."
            if (ok) main.postDelayed({ switchBack() }, 800)
            return
        }
        // senha esperando: outro app ou passou do tempo = descarta sem escrever; mesmo app, outro campo = espera o campo certo
        if (secret != null && (KeysLogic.expired(target, now) || info.packageName != target?.pkg)) clear()
        val app = appLabel(info.packageName)
        sub?.text = app?.let { "Para: $it" } ?: "Para este campo"
        guide?.text = KeysLogic.guide(KeysLogic.isPasswordField(info.inputType), app, null)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        main.removeCallbacksAndMessages(null)
    }

    private fun openPicker() {
        val info = currentInputEditorInfo ?: return
        target = KeysLogic.Target(info.packageName ?: return, info.fieldId, System.currentTimeMillis())
        pending = null
        val i = android.content.Intent(this, SecretPickActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION)
            .putExtra(SecretPickActivity.EXTRA_APP, appLabel(info.packageName))
        runCatching { startActivity(i) }.onFailure { guide?.text = "Não consegui abrir as senhas agora. Abra o Hélio › Gavetas › Senhas e use \"Copiar\"." }
    }

    private fun switchBack() {
        clear()
        if (!switchToPreviousInputMethod()) runCatching { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
    }
}
