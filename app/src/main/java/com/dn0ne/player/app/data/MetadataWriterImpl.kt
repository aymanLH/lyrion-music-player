package com.dn0ne.player.app.data

import android.app.RecoverableSecurityException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Context.CLIPBOARD_SERVICE
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import com.dn0ne.player.app.domain.metadata.Metadata
import com.dn0ne.player.app.domain.result.DataError
import com.dn0ne.player.app.domain.result.Result
import com.dn0ne.player.app.domain.track.Track
import com.dn0ne.player.app.domain.track.format
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.audio.exceptions.CannotReadException
import org.jaudiotagger.audio.exceptions.CannotWriteException
import org.jaudiotagger.audio.exceptions.NoWritePermissionsException
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.id3.valuepair.ImageFormats
import org.jaudiotagger.tag.images.AndroidArtwork
import org.jaudiotagger.tag.reference.PictureTypes
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

class MetadataWriterImpl(
    private val context: Context
) : MetadataWriter {
    private val logTag = "Metadata Writer"

    override val unsupportedArtworkEditFormats: List<String>
        get() = listOf("flac", "ogg")

    override fun writeMetadata(
        track: Track,
        metadata: Metadata,
        onSecurityError: (IntentSender) -> Unit
    ): Result<Unit, DataError.Local> {
        var file: File? = null
        try {
            context.contentResolver.openInputStream(track.uri)?.use { input ->
                val temp = TempAudioCache.create(context, track.format)
                FileOutputStream(temp).use { output ->
                    input.copyTo(output)
                }
                file = temp
            }

            val temp = file ?: return Result.Error(DataError.Local.NoReadPermission)

            if (track.format.equals("opus", ignoreCase = true)) {
                // jaudiotagger 3.0.1 has no .opus reader, and its OggFileReader
                // rejects OpusHead, so the OpusTags packet is edited at the Ogg
                // page level instead.
                try {
                    OpusTagEditor.update(temp, metadata)
                } catch (e: Exception) {
                    Log.w(logTag, "Failed to write OPUS tags", e)
                    return Result.Error(DataError.Local.FailedToRead)
                }
            } else {
                val audioFile =
                    AudioFileIO.read(temp) ?: return Result.Error(DataError.Local.FailedToRead)
                val tag = audioFile.tagAndConvertOrCreateAndSetDefault
                    ?: return Result.Error(DataError.Local.FailedToRead)

                metadata.run {
                    title?.let {
                        tag.setField(FieldKey.TITLE, it)
                    }

                    album?.let {
                        tag.setField(FieldKey.ALBUM, it)
                    }

                    artist?.let {
                        tag.setField(FieldKey.ARTIST, it)
                    }

                    albumArtist?.let {
                        tag.setField(FieldKey.ALBUM_ARTIST, it)
                    }

                    genre?.let {
                        tag.setField(FieldKey.GENRE, it)
                    }

                    year?.let {
                        tag.setField(FieldKey.YEAR, it)
                    }

                    trackNumber?.let {
                        tag.setField(FieldKey.TRACK, it)
                    }

                    coverArtBytes?.let { artBytes ->
                        val cover = AndroidArtwork.createArtworkFromFile(temp)
                        cover.binaryData = artBytes
                        cover.mimeType =
                            ImageFormats.getMimeTypeForBinarySignature(artBytes)
                        cover.pictureType = PictureTypes.DEFAULT_ID
                        cover.description = ""
                        tag.deleteArtworkField()
                        tag.setField(cover)
                    }

                    lyrics?.let {
                        tag.setField(FieldKey.LYRICS, it)
                    }
                }

                AudioFileIO.write(audioFile)
            }

            try {
                context.contentResolver.openOutputStream(track.uri)?.use { output ->
                    FileInputStream(temp).use { input ->
                        input.copyTo(output)
                    }
                }
                MediaScannerConnection.scanFile(context, arrayOf(track.data), null, null)
                return Result.Success(Unit)
            } catch (e: SecurityException) {
                // MediaStore doesn't let apps write media items they don't own.
                // Ask the user for write access to this file and let the caller
                // retry once it's granted. On Android 11+ a plain
                // RecoverableSecurityException is not guaranteed, so the request
                // has to be created explicitly.
                val intentSender = getWritePermissionIntentSender(e, track.uri)
                    ?: throw NoWritePermissionsException(e.message, e)

                onSecurityError(intentSender)
            }

            return Result.Error(DataError.Local.NoWritePermission)
        } catch (e: CannotWriteException) {
            Log.d(logTag, e.message, e)
            val clipboardManager =
                context.getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
            val clip =
                ClipData.newPlainText(
                    null,
                    e.message + "\n" + e.stackTrace.joinToString("\n")
                )
            clipboardManager?.setPrimaryClip(clip)
            return Result.Error(DataError.Local.NoWritePermission)
        } catch (e: CannotReadException) {
            Log.d(logTag, e.message, e)
            val clipboardManager =
                context.getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
            val clip =
                ClipData.newPlainText(
                    null,
                    e.message + "\n" + e.stackTrace.joinToString("\n")
                )
            clipboardManager?.setPrimaryClip(clip)
            return Result.Error(DataError.Local.FailedToRead)
        } catch (e: NoWritePermissionsException) {
            Log.d(logTag, e.message, e)
            val clipboardManager =
                context.getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
            val clip =
                ClipData.newPlainText(
                    null,
                    e.message + "\n" + e.stackTrace.joinToString("\n")
                )
            clipboardManager?.setPrimaryClip(clip)
            return Result.Error(DataError.Local.NoWritePermission)
        } catch (e: Exception) {
            Log.d(logTag, e.message, e)
            val clipboardManager =
                context.getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
            val clip =
                ClipData.newPlainText(
                    null,
                    e.message + "\n" + e.stackTrace.joinToString("\n")
                )
            clipboardManager?.setPrimaryClip(clip)
            return Result.Error(DataError.Local.Unknown)
        } catch (e: java.lang.Exception) {
            Log.d(logTag, e.message, e)
            val clipboardManager =
                context.getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
            val clip =
                ClipData.newPlainText(
                    null,
                    e.message + "\n" + e.stackTrace.joinToString("\n")
                )
            clipboardManager?.setPrimaryClip(clip)
            return Result.Error(DataError.Local.Unknown)
        } finally {
            // The temp copy is a full duplicate of the audio file. Remove it on
            // every exit path, not only the success path.
            file?.delete()
        }
    }

    /**
     * Builds the system consent prompt that grants this app write access to
     * [uri], or returns null when the platform offers no way to ask.
     */
    private fun getWritePermissionIntentSender(
        e: SecurityException,
        uri: Uri
    ): IntentSender? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                MediaStore.createWriteRequest(context.contentResolver, listOf(uri))
            }.getOrNull()?.let { return it.intentSender }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return (e as? RecoverableSecurityException)
                ?.userAction
                ?.actionIntent
                ?.intentSender
        }

        return null
    }
}