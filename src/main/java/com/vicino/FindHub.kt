package com.vicino

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.google.android.material.button.MaterialButton

internal fun Context.findHubButton() = MaterialButton(this, null,
    com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
    text = "Apri Find Hub di Google"
    isAllCaps = false
    cornerRadius = context.dp(24)
    minHeight = context.dp(48)
    setOnClickListener {
        val ctx = it.context
        val opened = runCatching {
            val launch = ctx.packageManager.getLaunchIntentForPackage("com.google.android.apps.adm")
            if (launch != null) { ctx.startActivity(launch); true } else false
        }.getOrDefault(false)
        if (!opened) runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://android.com/find")))
        }.onFailure { Toast.makeText(ctx, "Apri Find Hub o installa un browser", Toast.LENGTH_LONG).show() }
    }
}
