package com.snaphost.pro.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.snaphost.pro.R

object ChromeLauncher {

    fun openInChrome(context: Context, url: String) {
        val uri = Uri.parse(url)
        val chromeIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage("com.android.chrome")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(chromeIntent)
        } catch (_: Exception) {
            try {
                val fallbackIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallbackIntent)
            } catch (_: Exception) {
                Toast.makeText(context, "No browser found to open $url", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun copyToClipboard(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
    }

    fun fileIconResForName(fileName: String, isDirectory: Boolean, isExpanded: Boolean = false): Int {
        if (isDirectory) {
            return if (isExpanded) R.drawable.ic_folder_open else R.drawable.ic_folder
        }
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".html") || lower.endsWith(".htm") -> R.drawable.ic_file_html
            lower.endsWith(".css") || lower.endsWith(".scss") -> R.drawable.ic_file_css
            lower.endsWith(".jsx") -> R.drawable.ic_file_jsx
            lower.endsWith(".js") || lower.endsWith(".mjs") || lower.endsWith(".cjs") -> R.drawable.ic_file_js
            lower.endsWith(".ts") || lower.endsWith(".tsx") -> R.drawable.ic_file_ts
            lower.endsWith(".json") -> R.drawable.ic_file_json
            else -> R.drawable.ic_file_generic
        }
    }
}
