package ru.lab.photoexif

/** Чистая проверка компонентов URI; не зависит от Android и тестируется на JVM. */
object ImageUriRules {
    private val volumeName = Regex("[a-zA-Z0-9_-]+")
    private val itemId = Regex("[0-9]+")
    fun isImage(scheme: String?, authority: String?, path: List<String>): Boolean =
        scheme == "content" && authority == "media" && path.size == 4 &&
            volumeName.matches(path[0]) && path[1] == "images" && path[2] == "media" &&
            itemId.matches(path[3]) && path[3].toLongOrNull() != null
}
