package app.motion

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.view.*
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import java.io.File
import java.util.zip.ZipInputStream

class MainActivity : Activity() {
    private var web: WebView? = null
    private var last = 0L
    private val root by lazy { File(filesDir, "lessons").apply { mkdirs() } }

    override fun onCreate(state: Bundle?) { super.onCreate(state); home() }

    private fun home() {
        web?.destroy(); web = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(40, 60, 40, 40)
        }
        fun button(t: String, f: () -> Unit) = Button(this).apply {
            text = t; textSize = 18f; setOnClickListener { f() }; box.addView(this)
        }
        button("➕ انتخاب فایل HTML یا ZIP") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 1)
        }
        box.addView(TextView(this).apply {
            text = "ولوم بالا: بعدی  |  ولوم پایین: قبلی\nبرای حذف، نام درس را نگه دارید."
            textSize = 15f; setPadding(0, 30, 0, 30)
        })
        root.listFiles()?.sortedBy { it.name }?.forEach { dir ->
            button(dir.name) { open(dir) }.setOnLongClickListener {
                AlertDialog.Builder(this).setMessage("«${dir.name}» حذف شود؟")
                    .setPositiveButton("حذف") { _, _ -> dir.deleteRecursively(); home() }
                    .setNegativeButton("انصراف", null).show()
                true
            }
        }
        setContentView(ScrollView(this).apply { addView(box) })
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (res != RESULT_OK) return
        toast("در حال وارد کردن…")
        Thread {
            val error = runCatching { import(uri) }.exceptionOrNull()
            runOnUiThread { if (web == null) home(); toast(error?.let { "خطا: ${it.message}" } ?: "اضافه شد") }
        }.start()
    }

    private fun import(uri: Uri) {
        val name = contentResolver.query(uri, null, null, null, null)?.use {
            if (it.moveToFirst()) it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null
        } ?: "lesson.html"
        val ext = name.substringAfterLast('.').lowercase()
        require(ext in listOf("html", "htm", "zip")) { "فقط HTML یا ZIP" }
        val dir = File(root, name.substringBeforeLast('.') + "-" + System.currentTimeMillis() % 10000)
        dir.mkdirs()
        try {
            contentResolver.openInputStream(uri)!!.use { input ->
                if (ext != "zip") File(dir, "index.html").outputStream().use { input.copyTo(it) }
                else ZipInputStream(input).use { zip ->
                    generateSequence { zip.nextEntry }.filter { !it.isDirectory }.forEach { e ->
                        val out = File(dir, e.name)
                        require(out.canonicalPath.startsWith(dir.canonicalPath + File.separator)) { "ZIP نامعتبر" }
                        out.parentFile?.mkdirs()
                        out.outputStream().use { zip.copyTo(it) }
                    }
                }
            }
            require(page(dir) != null) { "فایل HTML پیدا نشد" }
        } catch (e: Exception) { dir.deleteRecursively(); throw e }
    }

    private fun page(dir: File): File? = dir.walkTopDown()
        .filter { it.isFile && it.extension.lowercase() in listOf("html", "htm") }
        .minByOrNull { it.path.count { c -> c == '/' } * 2 + if (it.name.startsWith("index")) 0 else 1 }

    private fun open(dir: File) {
        val file = page(dir) ?: return
        val view = WebView(this)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        view.webViewClient = WebViewClient()
        view.webChromeClient = WebChromeClient()
        view.loadUrl(Uri.fromFile(file).toString())
        web = view
        setContentView(view)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        fullscreen()
    }

    private fun fullscreen() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }

    override fun onWindowFocusChanged(focus: Boolean) {
        super.onWindowFocusChanged(focus)
        if (focus && web != null) fullscreen()
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val view = web ?: return super.dispatchKeyEvent(e)
        val next = when (e.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> true
            KeyEvent.KEYCODE_VOLUME_DOWN -> false
            else -> return super.dispatchKeyEvent(e)
        }
        val now = SystemClock.uptimeMillis()
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0 && now - last > 300) {
            last = now
            view.evaluateJavascript("($ADAPTER)($next)") { result ->
                if (result.contains("key")) toast("دکمه‌ای پیدا نشد؛ کلید جهت‌دار ارسال شد")
            }
        }
        return true
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (web != null) home() else finish() }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    companion object {
        private const val ADAPTER = """function(n){
          var m=window.MotionController, f=n?'next':'previous';
          if(m&&typeof m[f]==='function'){m[f]();return 'api';}
          var s=n?'#next,#nextBtn,#btnNext,#next-btn,.next,.next-btn,[data-action="next"]'
                 :'#prev,#prevBtn,#btnPrev,#prev-btn,#previous,.prev,.prev-btn,[data-action="prev"]';
          var a=Array.from(document.querySelectorAll(s));
          if(!a.length)a=Array.from(document.querySelectorAll('button,[role="button"],[onclick]'))
             .filter(function(e){return e.textContent.indexOf(n?'بعدی':'قبلی')>=0;});
          var b=a.find(function(e){return e.getClientRects().length>0;})||a[0];
          if(b){if(!b.disabled)b.click();return 'button';}
          var g=window[n?'nextSlide':'prevSlide']||window[n?'nextPage':'prevPage'];
          if(typeof g==='function'){g();return 'function';}
          var k=n?'ArrowRight':'ArrowLeft';
          (document.activeElement||document.body).dispatchEvent(new KeyboardEvent('keydown',{key:k,code:k,bubbles:true}));
          return 'key';
        }"""
    }
}
