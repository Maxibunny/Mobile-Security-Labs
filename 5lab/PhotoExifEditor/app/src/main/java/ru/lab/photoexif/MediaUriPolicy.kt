package ru.lab.photoexif

import android.net.Uri

/** Ограничивает файловые операции конкретным изображением MediaStore. */
object MediaUriPolicy {
    fun requireImage(uri: Uri) {
        // Проверяем URI до добавления служебного параметра setRequireOriginal.
        // Это дополнительная проверка, не замена системным разрешениям.
        require(uri.isHierarchical && uri.query == null && uri.fragment == null &&
            ImageUriRules.isImage(uri.scheme, uri.authority, uri.pathSegments)) {
            "Ожидается URI изображения MediaStore"
        }
    }
}
