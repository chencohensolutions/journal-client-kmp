package com.chencohensolution.journal

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The app must never change or delete the user's photos: it only reads the photo library. This scans every source
 * file of both apps and the shared logic and fails if anything that can write to MediaStore or PhotoKit, or a
 * permission that allows it, appears. Adding such a thing on purpose means changing this test, deliberately.
 */
class PhotoSafetyTest {
    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "settings.gradle.kts").exists() }

    private val forbidden = listOf(
        // Android: MediaStore and file writes outside the app's own storage.
        "createDeleteRequest", "createTrashRequest", "createWriteRequest", "createFavoriteRequest",
        "openOutputStream", "openFileDescriptor", "contentResolver.delete", "contentResolver.update",
        "contentResolver.insert", ".applyBatch(",
        // The same through a shorter name ("val resolver = context.contentResolver").
        " resolver.delete", " resolver.update", " resolver.insert", " resolver.openOutputStream", "MediaStore.setRequireOriginal", "Environment.getExternalStorage",
        "WRITE_EXTERNAL_STORAGE", "MANAGE_EXTERNAL_STORAGE", "MANAGE_MEDIA", "ACCESS_MEDIA_LOCATION",
        // Android: writes in folders picked with the system's folder picker (the Storage Access Framework).
        "deleteDocument", "createDocument", "renameDocument", "moveDocument", "copyDocument", "FLAG_GRANT_WRITE_URI_PERMISSION",
        // iOS: PhotoKit changes, and the add-only permission.
        "performChanges", "PHAssetChangeRequest", "PHAssetCreationRequest", "PHAssetCollectionChangeRequest",
        "deleteAssets", "PHContentEditingOutput", "NSPhotoLibraryAddUsageDescription", "UIImageWriteToSavedPhotosAlbum",
        // iOS: reaching into folders picked with the Files folder picker.
        "startAccessingSecurityScopedResource",
    )

    /**
     * Read-only exceptions, each only in the files named (allowed by the owner on Oct 18, 2026, to group the Unsorted
     * tab by where photos were taken): MediaStore hides a photo's GPS unless the app holds ACCESS_MEDIA_LOCATION and
     * opens the original with setRequireOriginal, which returns a URI to read; neither can write. Backup reads the
     * original the same way (agreed Oct 19, 2026: the server must get the file byte for byte, GPS included).
     */
    private val readOnlyExceptions = mapOf(
        // Not read-only, and the only such exceptions: "Delete from this phone" and "Free up space" (asked for by the
        // owner on Oct 20, 2026) ask Android to move photos to the gallery's trash, only after the server confirmed it
        // holds them ("Free up space" also hashes both copies again). Android confirms with its own prompt, unless the
        // user gave the app "Media management" access (MANAGE_MEDIA) in system settings. Only in PhotoRemoval.kt.
        // Free up space in the background, and a JPEG replaced by its JPEG XL (below), trash through AndroidPhotoTrash.kt,
        // only with "Media management" access.
        "createTrashRequest" to setOf("PhotoRemoval.kt", "AndroidPhotoTrash.kt"),
        // Not read-only, and the only place the app writes into the photo library: backup's "Keep JPEG XL on this phone"
        // (asked for by the owner on Oct 28, 2026, off by default) writes the JPEG XL the server confirmed it holds into
        // the JPEG's folder, as the app's own new photo, and then moves the JPEG to the trash; when that fails, it
        // deletes only the JPEG XL it wrote. Only in PhotoReplacement.kt.
        // Its emulator test makes a JPEG of its own to replace, and deletes only what it made.
        "contentResolver.insert" to setOf("PhotoReplacement.kt", "PhotoReplacementDeviceTest.kt"),
        "contentResolver.update" to setOf("PhotoReplacement.kt"),
        "contentResolver.delete" to setOf("PhotoReplacement.kt", "PhotoReplacementDeviceTest.kt"),
        // The same on iOS (approved by the owner for "Delete from this phone" and "Free up space"): PhotoKit deletes
        // photos the server confirmed it holds, to Recently Deleted, always behind iOS's own prompt. Only in
        // PhotoRemoval.swift.
        "performChanges" to setOf("PhotoRemoval.swift"),
        "PHAssetChangeRequest" to setOf("PhotoRemoval.swift"),
        "deleteAssets" to setOf("PhotoRemoval.swift"),
        "MANAGE_MEDIA" to setOf("PhotoRemoval.kt", "AndroidManifest.xml", "PhotoReplacementDeviceTest.kt"),
        "MediaStore.setRequireOriginal" to setOf("AndroidPlaceReader.kt", "AndroidMediaFiles.kt"),
        // Not read-only, and never the photo library: backup of calls and recordings (asked for by the owner on Oct 25,
        // 2026) keeps write access to the folders the user picks with the system's folder picker (LibraryActions.kt
        // asks for it), so that "Free up space" can delete sound files the server confirmed it holds, after the app's
        // own dialog, and a WAV can be replaced by its FLAC once the server confirmed the FLAC (writing the FLAC into
        // the folder). These folders have no trash: deleted is gone for good, which the owner accepted. Only in
        // AndroidSoundRemoval.kt.
        "openOutputStream" to setOf("AndroidSoundRemoval.kt", "PhotoReplacement.kt", "PhotoReplacementDeviceTest.kt"),
        " resolver.openOutputStream" to setOf("AndroidSoundRemoval.kt"),
        "deleteDocument" to setOf("AndroidSoundRemoval.kt"),
        "createDocument" to setOf("AndroidSoundRemoval.kt"),
        "FLAG_GRANT_WRITE_URI_PERMISSION" to setOf("LibraryActions.kt"),
        // The same on iOS (Oct 26, 2026): the folders picked in Files are read, and written only to delete what the
        // server confirmed and to replace a WAV by its FLAC, all in IosSoundFolders.kt.
        "startAccessingSecurityScopedResource" to setOf("IosSoundFolders.kt"),
        "ACCESS_MEDIA_LOCATION" to setOf("AndroidPlaceReader.kt", "AndroidManifest.xml", "LibraryActions.kt"),
    )

    @Test
    fun nothingCanModifyOrDeletePhotos() {
        val sources = listOf("sharedLogic/src", "androidApp/src", "iosApp/iosApp")
            .map { File(root, it) }
            .onEach { assertTrue(it.isDirectory, "missing $it") }
            .flatMap { dir -> dir.walkTopDown().filter { it.isFile && it.extension in setOf("kt", "swift", "xml", "plist") }.toList() }
            .filterNot { it.name == "PhotoSafetyTest.kt" }
        assertTrue(sources.size > 20, "found only ${sources.size} source files under $root")

        val hits = sources.flatMap { file ->
            file.readLines().mapIndexedNotNull { index, line ->
                forbidden.firstOrNull { it in line && file.name !in readOnlyExceptions[it].orEmpty() }
                    ?.let { "${file.relativeTo(root)}:${index + 1}: uses $it" }
            }
        }
        if (hits.isNotEmpty()) fail("Code that could change or delete photos:\n" + hits.joinToString("\n"))
    }

    @Test
    fun theAndroidAppOnlyAsksToReadMedia() {
        val manifest = File(root, "androidApp/src/main/AndroidManifest.xml").readText()
        val permissions = Regex("""uses-permission android:name="([^"]+)"""").findAll(manifest).map { it.groupValues[1] }.toSet()
        val allowed = setOf(
            "android.permission.INTERNET",
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VIDEO",
            "android.permission.READ_MEDIA_VISUAL_USER_SELECTED",
            // Read-only: un-hides GPS in what the app reads (see readOnlyExceptions).
            "android.permission.ACCESS_MEDIA_LOCATION",
            // Not read-only: "Free up space" moves photos the server has to the trash without a prompt each time,
            // once the user turns on "Media management" access (see readOnlyExceptions).
            "android.permission.MANAGE_MEDIA",
            // Not about photos: Android 17 needs it to reach the journal server on the local network.
            "android.permission.ACCESS_LOCAL_NETWORK",
            // Not about photos: backup runs in the background with a progress notification, and checks the network.
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.ACCESS_NETWORK_STATE",
            // Not about photos: Android only tells an app the Wi-Fi network's name ("only on these networks") with
            // location permission, also in the background.
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.ACCESS_BACKGROUND_LOCATION",
            // Not about photos: Hidden collections opens behind the phone's lock (BiometricPrompt).
            "android.permission.USE_BIOMETRIC",
            // The app updating itself from its GitHub releases (Dec 26, 2026): installs only Journal's own APK.
            "android.permission.REQUEST_INSTALL_PACKAGES",
            "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION",
            "android.permission.ENFORCE_UPDATE_OWNERSHIP",
            // Not about photos: keeps the Wi-Fi awake while casting to a TV, so the TV can reach the phone.
            "android.permission.WAKE_LOCK",
            "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK",
        )
        assertTrue(permissions.isNotEmpty() && allowed.containsAll(permissions), "unexpected permissions: ${permissions - allowed}")
    }
}
