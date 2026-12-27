package io.github.freaka2.grbox.core

enum class PhotoKind { JPEG, RAW, VIDEO }

/** A file on the camera, such as `100RICOH/R0000001.JPG`. */
data class Photo(val folder: String, val file: String) {
    val path: String get() = "$folder/$file"

    /** Null for file types the app does not import. */
    val kind: PhotoKind? get() = format?.first
    val mimeType: String? get() = format?.second

    private val format: Pair<PhotoKind, String>?
        get() = when (file.substringAfterLast('.', "").uppercase()) {
            "JPG", "JPEG" -> PhotoKind.JPEG to "image/jpeg"
            "DNG" -> PhotoKind.RAW to "image/x-adobe-dng"
            "PEF" -> PhotoKind.RAW to "image/x-pentax-pef" // Pentax only, and the default there.
            "MOV" -> PhotoKind.VIDEO to "video/quicktime"
            else -> null
        }

    companion object {
        private val SAFE_NAME = Regex("[A-Za-z0-9_][A-Za-z0-9_.-]*")

        /** Names come from the network and end up in URLs and local paths. */
        fun isSafeName(name: String) = SAFE_NAME.matches(name)
    }
}
