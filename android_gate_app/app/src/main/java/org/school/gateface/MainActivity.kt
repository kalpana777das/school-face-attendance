package org.school.gateface

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.*
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.util.Log
import android.view.View
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.io.ByteArrayOutputStream
import java.util.Locale

@androidx.camera.core.ExperimentalGetImage
class MainActivity : ComponentActivity() {

    // UI
    private lateinit var previewView: PreviewView
    private lateinit var statusText: TextView
    private lateinit var welcomeText: TextView
    private lateinit var aiHintText: TextView

    // Core
    private lateinit var faceEmbedder: FaceEmbedder
    private lateinit var tts: TextToSpeech

    // Timing
    private var lastEmbeddingTime = 0L
    private val EMBED_INTERVAL_MS = 1500L

    private var lastWelcomeTime = 0L
    private val WELCOME_HOLD_MS = 2500L

    // Permission
    private val cameraPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            if (it) startCamera()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Bind UI
        previewView = findViewById(R.id.previewView)
        statusText = findViewById(R.id.statusText)
        welcomeText = findViewById(R.id.welcomeText)
        aiHintText = findViewById(R.id.aiHintText)

        welcomeText.visibility = View.INVISIBLE

        // Init
        faceEmbedder = FaceEmbedder(this)
        tts = TextToSpeech(this) { tts.language = Locale.US }

        aiHintText.text = "👋 Please stand in front of the camera"

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)

        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }

            val faceDetector = FaceDetection.getClient(
                FaceDetectorOptions.Builder()
                    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                    .build()
            )

            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()

            analysis.setAnalyzer(ContextCompat.getMainExecutor(this)) { imageProxy ->
                processImage(imageProxy, faceDetector)
            }

            cameraProvider.unbindAll()
            cameraProvider.bindToLifecycle(
                this,
                CameraSelector.DEFAULT_FRONT_CAMERA,
                preview,
                analysis
            )
        }, ContextCompat.getMainExecutor(this))
    }

    private fun processImage(
        imageProxy: ImageProxy,
        detector: com.google.mlkit.vision.face.FaceDetector
    ) {
        val mediaImage = imageProxy.image ?: run {
            imageProxy.close()
            return
        }

        val image = InputImage.fromMediaImage(
            mediaImage,
            imageProxy.imageInfo.rotationDegrees
        )

        detector.process(image)
            .addOnSuccessListener { faces ->

                when {
                    faces.size == 1 -> {
                        statusText.text = "Face detected"
                        statusText.setBackgroundColor(0x6600AA00)
                        aiHintText.text = "⏳ Processing..."

                        val now = SystemClock.elapsedRealtime()
                        if (now - lastEmbeddingTime > EMBED_INTERVAL_MS) {
                            lastEmbeddingTime = now

                            val bitmap = imageProxyToBitmap(imageProxy)
                            val faceBitmap = cropFace(bitmap, faces[0].boundingBox)

                            val embedding = faceEmbedder.getEmbedding(faceBitmap)
                            Log.d("FACE_EMBED", "Embedding size = ${embedding.size}")

                            ServerClient.sendEmbedding(
                                embedding = embedding,
                                mode = "ENTRY"
                            ) { status, name ->
                                runOnUiThread {
                                    handleServerResponse(status, name)
                                }
                            }
                        }
                    }

                    faces.size > 1 -> {
                        statusText.text = "⚠️ One at a time please"
                        statusText.setBackgroundColor(0x66AA0000)
                        aiHintText.text = "Please enter one by one"
                    }

                    else -> {
                        statusText.text = "No face detected"
                        statusText.setBackgroundColor(0x66000000)
                        aiHintText.text = "👋 Please stand in front of the camera"
                        hideWelcomeIfNeeded()
                    }
                }
            }
            .addOnCompleteListener {
                imageProxy.close()
            }
    }

    private fun handleServerResponse(status: String, name: String?) {
        when (status) {
            "ENTRY_RECORDED" -> {
                lastWelcomeTime = SystemClock.elapsedRealtime()
                welcomeText.text = "Good Morning\n$name 😊"
                welcomeText.visibility = View.VISIBLE
                aiHintText.text = "✅ Attendance recorded"
                speak("Good morning $name")
            }

            "ALREADY_ENTERED" -> {
                aiHintText.text = "$name already entered"
            }

            "NO_MATCH" -> {
                aiHintText.text = "Face not recognized"
            }

            "IGNORED" -> {
                aiHintText.text = "Entry mode OFF"
            }

            "DAY_CLOSED" -> {
                aiHintText.text = "School day closed"
            }

            else -> {
                aiHintText.text = "Server error"
            }
        }
    }

    private fun hideWelcomeIfNeeded() {
        if (welcomeText.visibility == View.VISIBLE) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastWelcomeTime > WELCOME_HOLD_MS) {
                welcomeText.visibility = View.INVISIBLE
            }
        }
    }

    // -------- Image Conversion --------
    private fun imageProxyToBitmap(imageProxy: ImageProxy): Bitmap {
        val yBuffer = imageProxy.planes[0].buffer
        val uBuffer = imageProxy.planes[1].buffer
        val vBuffer = imageProxy.planes[2].buffer

        val ySize = yBuffer.remaining()
        val uSize = uBuffer.remaining()
        val vSize = vBuffer.remaining()

        val nv21 = ByteArray(ySize + uSize + vSize)
        yBuffer.get(nv21, 0, ySize)
        vBuffer.get(nv21, ySize, vSize)
        uBuffer.get(nv21, ySize + vSize, uSize)

        val yuvImage = YuvImage(
            nv21,
            ImageFormat.NV21,
            imageProxy.width,
            imageProxy.height,
            null
        )

        val out = ByteArrayOutputStream()
        yuvImage.compressToJpeg(
            Rect(0, 0, imageProxy.width, imageProxy.height),
            90,
            out
        )

        return BitmapFactory.decodeByteArray(out.toByteArray(), 0, out.size())
    }

    private fun cropFace(bitmap: Bitmap, box: Rect): Bitmap {
        val x = box.left.coerceAtLeast(0)
        val y = box.top.coerceAtLeast(0)
        val w = box.width().coerceAtMost(bitmap.width - x)
        val h = box.height().coerceAtMost(bitmap.height - y)
        return Bitmap.createBitmap(bitmap, x, y, w, h)
    }

    private fun speak(text: String) {
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, null)
    }

    override fun onDestroy() {
        super.onDestroy()
        tts.shutdown()
    }
}
