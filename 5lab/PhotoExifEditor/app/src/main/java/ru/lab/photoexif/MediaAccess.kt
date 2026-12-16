package ru.lab.photoexif

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings

/** Политика разрешений Android: чтение, GPS и согласие на запись одного файла. */
class MediaAccess(private val activity: Activity) {
    // Проверяем фактические разрешения, а не результаты прошлых диалогов.
    fun granted(permission: String) = activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    fun gpsGranted() = granted(Manifest.permission.ACCESS_MEDIA_LOCATION)
    // Android 13+ использует READ_MEDIA_IMAGES, Android 11–12 — READ_EXTERNAL_STORAGE.
    fun fullRead() = if (Build.VERSION.SDK_INT >= 33) granted(Manifest.permission.READ_MEDIA_IMAGES)
        else granted(Manifest.permission.READ_EXTERNAL_STORAGE)
    // Android 14+ может предоставить доступ только к выбранным пользователем фото.
    fun partialRead() = Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    fun canRead() = fullRead() || partialRead()

    // Запрашиваем чтение медиа и доступ к оригинальным координатам, но не текущую геолокацию.
    fun requestLibrary(requestCode: Int) {
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 33) permissions.add(Manifest.permission.READ_MEDIA_IMAGES)
        else permissions.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        if (Build.VERSION.SDK_INT >= 34) permissions.add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        if (!gpsGranted()) permissions.add(Manifest.permission.ACCESS_MEDIA_LOCATION)
        activity.requestPermissions(permissions.toTypedArray(), requestCode)
    }

    fun requestGps(requestCode: Int) = activity.requestPermissions(arrayOf(Manifest.permission.ACCESS_MEDIA_LOCATION), requestCode)

    fun openSettings() = activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${activity.packageName}")))

    // Android сам выдаёт временное право записи только после подтверждения.
    fun requestWrite(photo: MediaPhoto, requestCode: Int) {
        MediaUriPolicy.requireImage(photo.uri)
        val request = MediaStore.createWriteRequest(activity.contentResolver, listOf(photo.uri))
        activity.startIntentSenderForResult(request.intentSender, requestCode, null, 0, 0, 0)
    }
}
