package com.example.expense_tracker.data.receipt

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * OCR paragonu na telefonie (Google ML Kit Text Recognition – działa bez internetu).
 * Zwraca wiersze paragonu od góry do dołu, gotowe dla [ReceiptParser].
 */
@Singleton
class ReceiptTextRecognizer @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    /** Rzuca wyjątek, gdy zdjęcia nie da się wczytać lub rozpoznawanie się nie powiedzie. */
    suspend fun recognizeLines(uri: Uri): List<String> {
        val image = withContext(Dispatchers.IO) { InputImage.fromFilePath(context, uri) }
        val text = process(image)
        return withContext(Dispatchers.Default) {
            ReceiptLineGrouper.group(text.toFragments())
        }
    }

    // ML Kit działa na Task (Google Play Services) – zamieniamy go na funkcję suspend
    private suspend fun process(image: InputImage): Text =
        suspendCancellableCoroutine { continuation ->
            recognizer.process(image)
                .addOnSuccessListener { continuation.resume(it) }
                .addOnFailureListener { continuation.resumeWithException(it) }
        }

    private fun Text.toFragments(): List<TextFragment> =
        textBlocks.flatMap { block -> block.lines }.mapNotNull { line ->
            val box = line.boundingBox ?: return@mapNotNull null
            TextFragment(text = line.text, left = box.left, top = box.top, bottom = box.bottom)
        }
}