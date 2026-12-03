package com.example.origamipdf

/**
 * JNI Bridge for the precompiled liborigami_core.so native library.
 * Package name must remain com.example.origamipdf to match exported JNI symbols.
 */
object NativeEngine {
    private var isLoaded = false

    @Synchronized
    fun load(): Boolean {
        if (isLoaded) return true
        return try {
            System.loadLibrary("origami_core")
            isLoaded = true
            true
        } catch (t: Throwable) {
            false
        }
    }

    // Expose logical session IDs, not raw pointers: asynchronous callbacks belonging
    // to a closed document can never address a newly opened document at a reused address.
    private val sessions = HashMap<Long, Long>()
    private var nextSession = 1L

    @Synchronized
    fun openPdfIfAvailable(path: String): Long {
        if (!load()) return 0L
        return try {
            val ptr = openPdf(path)
            if (ptr == 0L) return 0L
            val id = nextSession++
            sessions[id] = ptr
            id
        } catch (e: UnsatisfiedLinkError) {
            android.util.Log.w("NativeEngine", "Native PDF entry point unavailable", e)
            0L
        }
    }

    @Synchronized
    fun closePdfSafely(id: Long) {
        val ptr = sessions.remove(id) ?: return
        try { closePdf(ptr) } catch (e: UnsatisfiedLinkError) {
            android.util.Log.w("NativeEngine", "Native PDF close unavailable", e)
        }
    }

    @Synchronized
    fun isDocumentOpen(id: Long): Boolean = sessions.containsKey(id)

    @Synchronized
    fun readPageText(id: Long, page: Int): String = sessions[id]?.let {
        try { extractPageTextFromPtr(it, page) } catch (_: UnsatisfiedLinkError) { "" }
    }.orEmpty()

    @Synchronized
    fun readPageGeometry(id: Long, page: Int): String = sessions[id]?.let {
        try { extractPageGeometryFromPtr(it, page) } catch (_: UnsatisfiedLinkError) { "" }
    }.orEmpty()

    @Synchronized
    fun searchPage(id: Long, page: Int, query: String): String = sessions[id]?.let {
        try { searchPageFromPtr(it, page, query) } catch (_: UnsatisfiedLinkError) { "" }
    }.orEmpty()

    external fun initEngine(platform: String): String
    external fun openPdf(path: String): Long
    external fun closePdf(ptr: Long)
    external fun extractPageTextFromPtr(ptr: Long, pageNum: Int): String
    external fun extractPageGeometryFromPtr(ptr: Long, pageNum: Int): String
    external fun searchPageFromPtr(ptr: Long, pageNum: Int, query: String): String
}
