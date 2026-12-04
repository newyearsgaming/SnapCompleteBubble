package com.snapcomplete.bubble

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Configures WebViews for SnapComplete and Google OAuth compatibility,
 * polyfills Picture-in-Picture APIs so SnapComplete's live <canvas> overlay
 * renders directly inside the floating bubble, and injects lightweight CSS tweaks.
 */
object WebViewConfigurator {

    private val WV_TOKEN_REGEX = Regex(";\\s*wv\\b")
    private val VERSION_TOKEN_REGEX = Regex("Version/[\\d.]+\\s*")
    private val CHROME_TOKEN_REGEX = Regex("Chrome/[\\d.]+")

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(
        context: Context,
        webView: WebView,
        textZoom: Int = 100,
        useDesktopUa: Boolean = false
    ) {
        val settings = webView.settings
        val defaultUa = WebSettings.getDefaultUserAgent(context)

        val targetUa = if (useDesktopUa) {
            val chromeToken = CHROME_TOKEN_REGEX.find(defaultUa)?.value ?: "Chrome/131.0.0.0"
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) $chromeToken Safari/537.36"
        } else {
            defaultUa
                .replace(WV_TOKEN_REGEX, "")
                .replace(VERSION_TOKEN_REGEX, "")
                .trim()
        }

        settings.userAgentString = targetUa
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.setSupportMultipleWindows(true)
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.mediaPlaybackRequiresUserGesture = false
        settings.textZoom = textZoom
        settings.builtInZoomControls = false
        settings.displayZoomControls = false

        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
        }

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)
    }

    /**
     * Installs a document-start shim for SnapComplete so that:
     * 1. `HTMLCanvasElement.prototype.captureStream` records the live overlay canvas.
     * 2. `navigator.mediaSession.setActionHandler` captures `previoustrack` / `nexttrack`.
     * 3. `video.requestPictureInPicture()` reveals the live `<canvas>` directly inside
     *    the bubble WebView alongside `⏮ Deck`, `⏭ Deck`, and `✕ Close` controls.
     */
    fun installPipOverlayShim(webView: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return

        val shimJs = """
            (function() {
                if (window.__scBubblePipInstalled) return;
                window.__scBubblePipInstalled = true;

                window.__scOverlayCanvas = null;
                window.__scMediaHandlers = {};

                // Hook canvas.captureStream to capture the offscreen overlay canvas
                if (typeof HTMLCanvasElement !== 'undefined' && HTMLCanvasElement.prototype.captureStream) {
                    var origCaptureStream = HTMLCanvasElement.prototype.captureStream;
                    HTMLCanvasElement.prototype.captureStream = function() {
                        window.__scOverlayCanvas = this;
                        return origCaptureStream.apply(this, arguments);
                    };
                }

                // Polyfill MediaMetadata and navigator.mediaSession (missing in Android WebView)
                if (typeof window.MediaMetadata === 'undefined') {
                    window.MediaMetadata = function(init) {
                        Object.assign(this, init || {});
                    };
                }

                if (typeof navigator !== 'undefined') {
                    if (navigator.mediaSession && navigator.mediaSession.setActionHandler) {
                        var origSetActionHandler = navigator.mediaSession.setActionHandler.bind(navigator.mediaSession);
                        navigator.mediaSession.setActionHandler = function(action, handler) {
                            console.log('[SC-BUBBLE] setActionHandler: ' + action + ' (' + typeof handler + ')');
                            if (typeof handler === 'function') {
                                window.__scMediaHandlers[action] = handler;
                            } else {
                                delete window.__scMediaHandlers[action];
                            }
                            try {
                                return origSetActionHandler(action, handler);
                            } catch (e) {
                                return undefined;
                            }
                        };
                    } else {
                        var fakeMediaSession = {
                            metadata: null,
                            playbackState: 'none',
                            setPositionState: function() {},
                            setActionHandler: function(action, handler) {
                                console.log('[SC-BUBBLE] polyfill setActionHandler: ' + action + ' (' + typeof handler + ')');
                                if (typeof handler === 'function') {
                                    window.__scMediaHandlers[action] = handler;
                                } else {
                                    delete window.__scMediaHandlers[action];
                                }
                            }
                        };
                        try {
                            Object.defineProperty(navigator, 'mediaSession', {
                                value: fakeMediaSession,
                                configurable: true,
                                enumerable: true
                            });
                        } catch (e) {
                            navigator.mediaSession = fakeMediaSession;
                        }
                    }

                    if (typeof MediaSession !== 'undefined' && MediaSession.prototype && MediaSession.prototype.setActionHandler) {
                        var origProtoSetAction = MediaSession.prototype.setActionHandler;
                        MediaSession.prototype.setActionHandler = function(action, handler) {
                            console.log('[SC-BUBBLE] proto setActionHandler: ' + action + ' (' + typeof handler + ')');
                            if (typeof handler === 'function') {
                                window.__scMediaHandlers[action] = handler;
                            } else {
                                delete window.__scMediaHandlers[action];
                            }
                            try {
                                return origProtoSetAction.apply(this, arguments);
                            } catch (e) {
                                return undefined;
                            }
                        };
                    }
                }

                // 1. Polyfill Document Picture-in-Picture API
                if (!('documentPictureInPicture' in window)) {
                    var pipWindow = null;
                    var pipFrame = null;
                    var enterListeners = [];
                    var onEnterHandler = null;

                    var docPip = {
                        get window() { return pipWindow; },
                        get onenter() { return onEnterHandler; },
                        set onenter(fn) { onEnterHandler = typeof fn === 'function' ? fn : null; },
                        addEventListener: function(type, fn) {
                            if (type === 'enter' && typeof fn === 'function' && enterListeners.indexOf(fn) === -1) {
                                enterListeners.push(fn);
                            }
                        },
                        removeEventListener: function(type, fn) {
                            if (type === 'enter') {
                                enterListeners = enterListeners.filter(function(item) { return item !== fn; });
                            }
                        },
                        requestWindow: async function(options) {
                            console.log('[SC-BUBBLE] documentPictureInPicture.requestWindow', options || {});
                            var oldFrame = document.getElementById('sc-bubble-pip-frame');
                            if (oldFrame && oldFrame.parentNode) oldFrame.parentNode.removeChild(oldFrame);

                            var iframe = document.createElement('iframe');
                            iframe.id = 'sc-bubble-pip-frame';
                            iframe.style.cssText = 'position:fixed !important;inset:0 !important;width:100vw !important;height:100vh !important;z-index:2147483647 !important;border:none !important;background:#0d1117 !important;margin:0 !important;padding:0 !important;';
                            (document.documentElement || document.body).appendChild(iframe);

                            pipFrame = iframe;
                            pipWindow = iframe.contentWindow;

                            try {
                                pipWindow.document.open();
                                pipWindow.document.write('<!DOCTYPE html><html><head><base href="' + location.origin + '/"><meta name="viewport" content="width=device-width,initial-scale=1"></head><body style="margin:0;background:#0d1117;color:#f3f4f6;"></body></html>');
                                pipWindow.document.close();
                            } catch (e) {}

                            pipWindow.close = function() {
                                var f = pipFrame;
                                var w = pipWindow;
                                pipFrame = null;
                                pipWindow = null;
                                if (w) {
                                    try { w.dispatchEvent(new Event('pagehide')); } catch (e) {}
                                }
                                if (f && f.parentNode) {
                                    f.parentNode.removeChild(f);
                                }
                            };

                            var evt = { type: 'enter', window: pipWindow };
                            if (typeof onEnterHandler === 'function') {
                                try { onEnterHandler(evt); } catch (e) {}
                            }
                            enterListeners.slice().forEach(function(fn) {
                                try { fn(evt); } catch (e) {}
                            });

                            return pipWindow;
                        }
                    };

                    try {
                        Object.defineProperty(window, 'documentPictureInPicture', {
                            value: docPip,
                            configurable: true,
                            enumerable: true
                        });
                    } catch (e) {
                        window.documentPictureInPicture = docPip;
                    }
                }

                // 2. Polyfill Video Picture-in-Picture API by displaying the live <canvas> directly
                var activeVideo = null;
                var activeCanvas = null;

                try {
                    Object.defineProperty(document, 'pictureInPictureEnabled', {
                        get: function() { return true; },
                        configurable: true
                    });
                    Object.defineProperty(document, 'pictureInPictureElement', {
                        get: function() { return activeVideo; },
                        configurable: true
                    });
                } catch (e) {}

                function ensureCanvasOverlayStyle() {
                    if (document.getElementById('sc-bubble-canvas-style')) return;
                    var style = document.createElement('style');
                    style.id = 'sc-bubble-canvas-style';
                    style.textContent =
                        'canvas[data-sc-bubble-active="1"] {' +
                        '  position: fixed !important;' +
                        '  top: 0 !important;' +
                        '  left: 0 !important;' +
                        '  width: 100vw !important;' +
                        '  height: calc(100vh - 38px) !important;' +
                        '  object-fit: contain !important;' +
                        '  display: block !important;' +
                        '  visibility: visible !important;' +
                        '  opacity: 1 !important;' +
                        '  z-index: 2147483646 !important;' +
                        '  background: #0d1117 !important;' +
                        '  margin: 0 !important;' +
                        '  padding: 0 !important;' +
                        '}';
                    (document.head || document.documentElement).appendChild(style);
                }

                function cleanupCanvasPip() {
                    var v = activeVideo;
                    var c = activeCanvas;
                    activeVideo = null;
                    activeCanvas = null;

                    if (c) {
                        c.removeAttribute('data-sc-bubble-active');
                    }
                    var backdrop = document.getElementById('sc-bubble-canvas-backdrop');
                    if (backdrop && backdrop.parentNode) backdrop.parentNode.removeChild(backdrop);

                    var controls = document.getElementById('sc-bubble-canvas-controls');
                    if (controls && controls.parentNode) controls.parentNode.removeChild(controls);

                    if (v) {
                        try { v.dispatchEvent(new Event('leavepictureinpicture')); } catch (e) {}
                    }
                }

                document.exitPictureInPicture = async function() {
                    console.log('[SC-BUBBLE] document.exitPictureInPicture');
                    cleanupCanvasPip();
                };

                if (typeof HTMLVideoElement !== 'undefined') {
                    HTMLVideoElement.prototype.requestPictureInPicture = async function() {
                        var video = this;
                        if (activeVideo && activeVideo !== video) {
                            cleanupCanvasPip();
                        }

                        var canvas = window.__scOverlayCanvas ||
                            document.querySelector('body > canvas') ||
                            document.querySelector('canvas');

                        if (!canvas) {
                            console.warn('[SC-BUBBLE] No overlay canvas found for requestPictureInPicture');
                            throw new DOMException('No overlay canvas found', 'NotSupportedError');
                        }

                        console.log('[SC-BUBBLE] canvas overlay active', {
                            width: canvas.width,
                            height: canvas.height
                        });

                        ensureCanvasOverlayStyle();

                        var root = document.documentElement || document.body;

                        var backdrop = document.getElementById('sc-bubble-canvas-backdrop');
                        if (!backdrop) {
                            backdrop = document.createElement('div');
                            backdrop.id = 'sc-bubble-canvas-backdrop';
                            backdrop.style.cssText = 'position:fixed !important;inset:0 !important;width:100vw !important;height:100vh !important;z-index:2147483645 !important;background:#0d1117 !important;margin:0 !important;padding:0 !important;';
                            root.appendChild(backdrop);
                        }

                        canvas.setAttribute('data-sc-bubble-active', '1');
                        activeCanvas = canvas;
                        activeVideo = video;

                        var controls = document.getElementById('sc-bubble-canvas-controls');
                        if (!controls) {
                            controls = document.createElement('div');
                            controls.id = 'sc-bubble-canvas-controls';
                            controls.style.cssText = 'position:fixed !important;left:0 !important;right:0 !important;bottom:0 !important;height:38px !important;z-index:2147483647 !important;background:#161b22 !important;border-top:1px solid #30363d !important;display:flex !important;align-items:center !important;justify-content:space-around !important;gap:6px !important;padding:0 8px !important;box-sizing:border-box !important;';

                            var btnStyle = 'flex:1;height:28px;border:1px solid #30363d;border-radius:6px;background:#1f2631;color:#f3f4f6;font-size:12px;font-weight:600;cursor:pointer;padding:0 8px;';

                            var btnPrev = document.createElement('button');
                            btnPrev.type = 'button';
                            btnPrev.textContent = '\u23EE Deck';
                            btnPrev.style.cssText = btnStyle;
                            btnPrev.onclick = function() {
                                var handlers = window.__scMediaHandlers || {};
                                var candidates = ['previoustrack', 'seekbackward', 'previousslide'];
                                for (var i = 0; i < candidates.length; i++) {
                                    var key = candidates[i];
                                    if (typeof handlers[key] === 'function') {
                                        console.log('[SC-BUBBLE] trigger ' + key);
                                        handlers[key]({ action: key });
                                        return;
                                    }
                                }
                                console.log('[SC-BUBBLE] no prev handler; keys=' + Object.keys(handlers).join(','));
                            };

                            var btnNext = document.createElement('button');
                            btnNext.type = 'button';
                            btnNext.textContent = '\u23ED Deck';
                            btnNext.style.cssText = btnStyle;
                            btnNext.onclick = function() {
                                var handlers = window.__scMediaHandlers || {};
                                var candidates = ['nexttrack', 'seekforward', 'nextslide'];
                                for (var i = 0; i < candidates.length; i++) {
                                    var key = candidates[i];
                                    if (typeof handlers[key] === 'function') {
                                        console.log('[SC-BUBBLE] trigger ' + key);
                                        handlers[key]({ action: key });
                                        return;
                                    }
                                }
                                console.log('[SC-BUBBLE] no next handler; keys=' + Object.keys(handlers).join(','));
                            };

                            var btnClose = document.createElement('button');
                            btnClose.type = 'button';
                            btnClose.textContent = '\u2715 Close';
                            btnClose.style.cssText = 'height:28px;border:1px solid #30363d;border-radius:6px;background:#261a1d;color:#fca5a5;font-size:12px;font-weight:600;cursor:pointer;padding:0 12px;';
                            btnClose.onclick = function() {
                                document.exitPictureInPicture();
                            };

                            controls.appendChild(btnPrev);
                            controls.appendChild(btnNext);
                            controls.appendChild(btnClose);
                            root.appendChild(controls);
                        }

                        try { video.dispatchEvent(new Event('enterpictureinpicture')); } catch (e) {}

                        return {
                            get width() { return window.innerWidth; },
                            get height() { return Math.max(0, window.innerHeight - 38); },
                            addEventListener: function() {},
                            removeEventListener: function() {}
                        };
                    };
                }

                // 3. Log window.open calls without breaking return value
                var origOpen = window.open;
                window.open = function() {
                    console.log('[SC-BUBBLE] window.open', arguments[0]);
                    return origOpen ? origOpen.apply(window, arguments) : null;
                };
            })();
        """.trimIndent()

        WebViewCompat.addDocumentStartJavaScript(
            webView,
            shimJs,
            setOf("https://snapcomplete.com", "https://www.snapcomplete.com")
        )
    }

    /**
     * Auto-clicks SnapComplete's "Overlay" button once per page load on /play/matches/overlay
     * so the live canvas overlay opens automatically inside the bubble.
     */
    fun autoLaunchOverlay(webView: WebView) {
        val js = """
            (function() {
                if (window.__scAutoClickedOverlay) return;
                var attempts = 0;
                var timer = setInterval(function() {
                    attempts++;
                    if (window.__scAutoClickedOverlay || document.pictureInPictureElement) {
                        clearInterval(timer);
                        return;
                    }
                    var btn = document.querySelector('.ov-pip-row button.game-btn');
                    if (!btn) {
                        var buttons = document.querySelectorAll('button');
                        for (var i = 0; i < buttons.length; i++) {
                            var text = (buttons[i].textContent || '').trim().toLowerCase();
                            if (text === 'overlay') {
                                btn = buttons[i];
                                break;
                            }
                        }
                    }
                    if (btn && !btn.disabled) {
                        var btnText = (btn.textContent || '').trim().toLowerCase();
                        if (btnText === 'overlay') {
                            window.__scAutoClickedOverlay = true;
                            clearInterval(timer);
                            console.log('[SC-BUBBLE] auto-clicked Overlay button');
                            btn.click();
                            return;
                        }
                    }
                    if (attempts >= 40) {
                        clearInterval(timer);
                    }
                }, 300);
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    /**
     * Injects subtle CSS tweaks to hide scrollbars, prevent accidental text selection
     * when tapping over a game, and keep horizontal overflow tidy in narrow windows.
     */
    fun injectOverlayTweaks(webView: WebView, compactCssEnabled: Boolean) {
        if (!compactCssEnabled) return
        val js = """
            (function() {
                if (document.getElementById('sc-bubble-tweaks')) return;
                var style = document.createElement('style');
                style.id = 'sc-bubble-tweaks';
                style.textContent = `
                    html, body {
                        overflow-x: hidden !important;
                        -webkit-user-select: none !important;
                        user-select: none !important;
                        -webkit-tap-highlight-color: transparent !important;
                    }
                    ::-webkit-scrollbar {
                        width: 3px !important;
                        height: 3px !important;
                    }
                    ::-webkit-scrollbar-thumb {
                        background: rgba(156, 163, 175, 0.35) !important;
                        border-radius: 3px !important;
                    }
                `;
                (document.head || document.documentElement).appendChild(style);
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }
}
