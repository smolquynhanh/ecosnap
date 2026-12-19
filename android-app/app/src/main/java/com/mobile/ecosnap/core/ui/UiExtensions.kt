package com.mobile.ecosnap.core.ui

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.os.SystemClock
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.snackbar.Snackbar
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.config.AppConfig
import com.mobile.ecosnap.core.theme.themeColor

fun View.setDebouncedClickListener(
    intervalMs: Long = AppConfig.DEFAULT_CLICK_DEBOUNCE_MS,
    onClick: (View) -> Unit,
) {
    var lastClickTime = 0L
    setOnClickListener { view ->
        val now = SystemClock.elapsedRealtime()
        if (now - lastClickTime >= intervalMs) {
            lastClickTime = now
            onClick(view)
        }
    }
}

fun View.visibleIf(condition: Boolean) {
    visibility = if (condition) View.VISIBLE else View.GONE
}

fun View.visible(show: Boolean) = visibleIf(show)

fun Context.toast(msg: String) {
    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}

fun View.snack(msg: String) {
    Snackbar.make(this, msg, Snackbar.LENGTH_LONG).show()
}

fun View.showEcoSnackbar(message: String, isError: Boolean = false) {
    val bgColor = if (isError) {
        ContextCompat.getColor(context, R.color.eco_error)
    } else {
        context.themeColor(R.attr.ecoPrimaryDark)
    }
    val textColor = ContextCompat.getColor(context, R.color.white)
    Snackbar.make(this, message, Snackbar.LENGTH_LONG)
        .setBackgroundTint(bgColor)
        .setTextColor(textColor)
        .show()
}

fun AppCompatActivity.setupToolbar(toolbar: MaterialToolbar, title: String? = null) {
    title?.let { toolbar.title = it }
    toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
}

fun Activity.hideKeyboard() {
    val focusView = currentFocus ?: window.decorView
    val imm = getSystemService(Activity.INPUT_METHOD_SERVICE) as? InputMethodManager
    imm?.hideSoftInputFromWindow(focusView.windowToken, 0)
}

fun darkerColor(color: Int, factor: Float = 0.72f): Int =
    Color.rgb(
        (Color.red(color) * factor).toInt(),
        (Color.green(color) * factor).toInt(),
        (Color.blue(color) * factor).toInt(),
    )
