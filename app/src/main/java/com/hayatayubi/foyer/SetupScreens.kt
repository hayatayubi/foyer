package com.hayatayubi.foyer

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

fun MainActivity.signInScreen(email: String, submit: (String, String, (String) -> Unit) -> Unit): View {
    val problem = problem()
    val emailBox = input(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, View.AUTOFILL_HINT_EMAIL_ADDRESS).apply {
        hint = "name@example.com"
        imeOptions = EditorInfo.IME_ACTION_NEXT
        setText(email)
    }
    val passwordBox = input(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, View.AUTOFILL_HINT_PASSWORD).apply {
        imeOptions = EditorInfo.IME_ACTION_DONE
    }
    val go = button("Sign In") {
        val name = emailBox.text.toString().trim()
        val password = passwordBox.text.toString()
        when {
            text != "Sign In" -> Unit // Already asking.
            name.isEmpty() || password.isEmpty() -> problem.say("Enter your Ring email and password.")
            else -> {
                text = "Signing In"
                problem.say("")
                // The TV's keyboard would otherwise sit on top of the answer.
                getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
                submit(name, password) { text = "Sign In"; problem.say(it) }
            }
        }
    }
    // Done on the TV's keyboard, or Enter on a real one.
    passwordBox.setOnEditorActionListener { _, _, _ -> go.requestFocus(); go.performClick(); true }
    val right = stack(12).apply {
        addView(field("Email", emailBox))
        addView(field("Password", passwordBox))
        addView(go)
        addView(problem)
        addView(small("Your password goes straight to Ring and is never saved. Foyer keeps only a sign-in token on this TV."))
        addView(small("Foyer is an independent app. It isn’t made or approved by Ring."))
    }
    (if (email.isEmpty()) emailBox else passwordBox).requestFocus()
    return screen("Sign In to Ring", about("See who’s at the door without leaving what you’re watching."), right)
}

fun MainActivity.codeScreen(fromApp: Boolean, submit: (String, (String) -> Unit) -> Unit): View {
    val problem = problem()
    val boxes = CodeBoxes(this)
    val again = button("Send a New Code") {
        if (text == "Send a New Code") {
            text = "Sending"
            submit("") { text = "Send a New Code"; problem.say(it); boxes.input.requestFocus() }
        }
    }
    var checking = false
    boxes.onDone = { code ->
        // The sixth digit sends it, and so does the keyboard's tick. Once is enough.
        if (!checking) {
            checking = true
            problem.say("Checking")
            submit(code) {
                checking = false
                boxes.input.setText("")
                boxes.input.requestFocus()
                problem.say(it)
            }
        }
    }
    val right = stack(12).apply {
        addView(boxes, LinearLayout.LayoutParams(MATCH_PARENT, px(104)))
        addView(problem)
        gap(2)
        if (!fromApp) addView(again)
    }
    boxes.input.requestFocus()
    return screen("Enter Your Code", about(if (fromApp) "Open your authenticator app and enter the code for Ring." else "Ring has sent a code to your phone or email to check it’s you."), right)
}

fun MainActivity.allowScreen(): View {
    val open = button("Open Settings") {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
    val right = stack(12).apply {
        listOf("Choose Open Settings below", "Select Foyer", "Turn it on, then press Back").forEachIndexed { i, words ->
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = round(Look.ROW, 18)
                setPadding(px(26), 0, px(26), 0)
                addView(label("${i + 1}", 23, Look.FAINT, 600), LinearLayout.LayoutParams(px(42), -2))
                addView(label(words, 23))
            }, LinearLayout.LayoutParams(MATCH_PARENT, px(70)))
        }
        gap(4)
        addView(open)
        addView(small("The TV will warn that Foyer can collect what you type. It says that about every app here. Foyer doesn’t: it only shows the pop-up."))
    }
    open.requestFocus()
    return screen("Allow Pop-Ups", about("This lets Foyer appear over films, apps and your home screen."), right)
}

fun MainActivity.readyScreen(done: () -> Unit): View {
    val test = button("Send a Test Ring") { FoyerService.test(this@readyScreen) }
    val right = stack(12).apply {
        addView(test)
        addView(button("Done") { done() })
    }
    test.requestFocus()
    return screen("You’re All Set", about().live { text = connection() + ".\nWhen someone rings, they’ll appear in the corner of your TV." }, right)
}

/** One line on how things stand with Ring. */
fun connection(): String {
    val names = Status.doorbells.map { it.name }
    return when {
        names.isEmpty() && Status.connected -> "No doorbell found on this Ring account"
        names.isEmpty() || !Status.connected -> "Connecting to Ring"
        names.size == 1 -> "${names[0]} is connected"
        else -> "${names.dropLast(1).joinToString(", ")} and ${names.last()} are connected"
    }
}

private fun TextView.say(words: String) {
    text = words
    visibility = if (words.isEmpty()) View.GONE else View.VISIBLE
}

private fun Context.problem() = small("").apply {
    setTextColor(Look.PROBLEM)
    size(20)
    visibility = View.GONE
    accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
}

private fun Context.small(text: String) = paragraph(text, 18, Look.FAINT).apply { setPadding(px(26), px(4), px(26), 0) }

private fun Context.input(type: Int, autofill: String) = EditText(this).apply {
    inputType = type
    // Set after the type, which would otherwise swap in its own font for passwords.
    typeface = inter(400)
    size(24)
    background = null
    includeFontPadding = false
    setPadding(0, 0, 0, 0)
    setSingleLine()
    if (type and InputType.TYPE_TEXT_VARIATION_PASSWORD != 0) transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
    setAutofillHints(autofill)
}

private fun Context.field(name: String, input: EditText) = LinearLayout(this).apply {
    val title = label(name, 24, weight = 500)
    gravity = Gravity.CENTER_VERTICAL
    setPadding(px(26), 0, px(26), 0)
    layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, px(72))
    addView(title, LinearLayout.LayoutParams(px(150), -2))
    addView(input, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
    input.contentDescription = name
    lifts(Look.ROW, focusOn = input) { picked ->
        title.setTextColor(if (picked) Look.BLACK else Look.WHITE)
        input.setTextColor(if (picked) Look.BLACK else Look.WHITE)
        input.setHintTextColor(if (picked) Look.PICKED_SOFT else Look.FAINT)
    }
}

/** Six boxes drawn over one ordinary text field, so the TV's own keyboard works as usual. */
private class CodeBoxes(context: Context) : FrameLayout(context) {
    var onDone: (String) -> Unit = {}
    private val boxes = List(LENGTH) { context.label("", 44, weight = 600).apply { gravity = Gravity.CENTER } }
    val input = EditText(context).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        filters = arrayOf(InputFilter.LengthFilter(LENGTH))
        imeOptions = EditorInfo.IME_ACTION_DONE
        background = null
        isCursorVisible = false
        setTextColor(0)
        contentDescription = "Code from Ring"
        setOnFocusChangeListener { _, _ -> draw() }
        setOnEditorActionListener { _, _, _ -> if (text.length >= 4) onDone(text.toString()); true }
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable) {
                draw()
                if (s.length == LENGTH) onDone(s.toString())
            }
        })
    }

    init {
        val row = LinearLayout(context)
        boxes.forEachIndexed { i, box ->
            row.addView(box, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { if (i > 0) marginStart = context.px(20) })
        }
        addView(row, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        addView(input, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        draw()
    }

    private fun draw() {
        val typed = input.text ?: return
        boxes.forEachIndexed { i, box ->
            box.text = typed.getOrNull(i)?.toString().orEmpty()
            val picked = input.hasFocus() && i == typed.length
            box.background = context.round(if (picked) Look.WHITE else Look.ROW, 18)
        }
    }

    private companion object { const val LENGTH = 6 }
}
