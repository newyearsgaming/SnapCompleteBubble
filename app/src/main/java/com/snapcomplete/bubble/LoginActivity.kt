package com.snapcomplete.bubble

import android.app.Dialog
import android.graphics.Color
import android.os.Bundle
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton

/**
 * Full-screen WebView activity for signing into SnapComplete (including Google OAuth popups)
 * and optionally capturing the exact overlay URL to load in the floating bubble.
 */
class LoginActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var txtCurrentUrl: TextView
    private lateinit var progressBar: ProgressBar
    private var popupDialog: Dialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        webView = findViewById(R.id.loginWebView)
        txtCurrentUrl = findViewById(R.id.txtCurrentUrl)
        progressBar = findViewById(R.id.progressBar)

        val btnBack = findViewById<MaterialButton>(R.id.btnBack)
        val btnUseUrl = findViewById<MaterialButton>(R.id.btnUseUrl)
        val btnDone = findViewById<MaterialButton>(R.id.btnDone)

        webView.setBackgroundColor(Color.parseColor("#0D1117"))
        WebViewConfigurator.configure(this, webView, textZoom = 100)

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean = false

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (!url.isNullOrBlank()) {
                    txtCurrentUrl.text = url
                }
                CookieManager.getInstance().flush()
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                progressBar.progress = newProgress
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                val popupWebView = WebView(this@LoginActivity)
                WebViewConfigurator.configure(this@LoginActivity, popupWebView, textZoom = 100)

                val dialog = Dialog(
                    this@LoginActivity,
                    android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen
                )
                dialog.setContentView(
                    popupWebView,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )

                popupWebView.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean = false

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        CookieManager.getInstance().flush()
                    }
                }

                popupWebView.webChromeClient = object : WebChromeClient() {
                    override fun onCloseWindow(window: WebView?) {
                        dialog.dismiss()
                        popupWebView.destroy()
                        popupDialog = null
                    }
                }

                dialog.setOnDismissListener {
                    popupWebView.destroy()
                    popupDialog = null
                }

                popupDialog = dialog
                dialog.show()

                val transport = resultMsg?.obj as? WebView.WebViewTransport
                transport?.webView = popupWebView
                resultMsg?.sendToTarget()
                return true
            }
        }

        btnBack.setOnClickListener {
            if (webView.canGoBack()) {
                webView.goBack()
            } else {
                finish()
            }
        }

        btnUseUrl.setOnClickListener {
            val currentUrl = webView.url
            if (!currentUrl.isNullOrBlank()) {
                Prefs.setOverlayUrl(this, currentUrl)
                Toast.makeText(
                    this,
                    "Saved overlay URL: $currentUrl",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        btnDone.setOnClickListener {
            CookieManager.getInstance().flush()
            finish()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    finish()
                }
            }
        })

        val initialUrl = Prefs.getOverlayUrl(this)
        txtCurrentUrl.text = initialUrl
        webView.loadUrl(initialUrl)
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    override fun onDestroy() {
        popupDialog?.dismiss()
        CookieManager.getInstance().flush()
        webView.destroy()
        super.onDestroy()
    }
}
