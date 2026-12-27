package io.github.freaka2.grbox.core

enum class PhotoKind(val mimeType: String) {
    JPEG("image/jpeg"),
    RAW("image/x-adobe-dng"),
    VIDEO("video/quicktime"),
}

/** A file on the camera, such as `100RICOH/R0000001.JPG`. */
data class Photo(val folder: String, val file: String) {
    val path: String get() = "$folder/$file"

    /** Null for file types the app does not import. */
    val kind: PhotoKind?
        get() = when (file.substringAfterLast('.', "").uppercase()) {
            "JPG", "JPEG" -> PhotoKind.JPEG
            "DNG" -> PhotoKind.RAW
            "MOV" -> PhotoKind.VIDEO
            else -> null
        }

    companion object {
        private val SAFE_NAME = Regex("[A-Za-z0-9_][A-Za-z0-9_.-]*")

        /** Names come from the network and end up in URLs and local paths. */
        fun isSafeName(name: String) = SAFE_NAME.matches(name)
    }
}
