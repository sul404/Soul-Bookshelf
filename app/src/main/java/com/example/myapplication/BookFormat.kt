package com.example.myapplication

enum class BookFormat(val textBook: Boolean = false) {
    PDF, EPUB(true), TXT(true), HTML(true), FB2(true), DOCX(true), CBZ, IMAGE, UNKNOWN;
    companion object {
        fun fromName(name: String): BookFormat = when (name.substringAfterLast('.', "").lowercase()) {
            "pdf" -> PDF; "epub" -> EPUB; "txt" -> TXT; "html", "htm", "xhtml" -> HTML
            "fb2" -> FB2; "docx" -> DOCX; "cbz" -> CBZ
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif" -> IMAGE
            else -> UNKNOWN
        }
        fun detect(name: String, mime: String?): BookFormat = fromName(name).takeIf { it != UNKNOWN } ?: when(mime) {
            "application/pdf" -> PDF; "application/epub+zip" -> EPUB; "text/plain" -> TXT
            "text/html", "application/xhtml+xml" -> HTML
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> DOCX
            "application/x-fictionbook+xml" -> FB2; "application/vnd.comicbook+zip", "application/x-cbz" -> CBZ
            else -> if (mime?.startsWith("image/") == true) IMAGE else UNKNOWN
        }
    }
}
