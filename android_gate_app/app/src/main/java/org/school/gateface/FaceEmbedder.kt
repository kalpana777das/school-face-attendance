package org.school.gateface

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.support.tensorbuffer.TensorBuffer
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

class FaceEmbedder(context: Context) {

    private val interpreter: Interpreter

    companion object {
        private const val MODEL_FILE = "facenet.tflite"
        private const val INPUT_SIZE = 160
        private const val EMBEDDING_SIZE = 512
    }

    init {
        val modelBuffer = loadModelFile(context)
        interpreter = Interpreter(modelBuffer)
    }

    private fun loadModelFile(context: Context): ByteBuffer {
        val fileDescriptor = context.assets.openFd(MODEL_FILE)
        val inputStream = FileInputStream(fileDescriptor.fileDescriptor)
        val fileChannel = inputStream.channel
        val startOffset = fileDescriptor.startOffset
        val declaredLength = fileDescriptor.declaredLength
        return fileChannel.map(FileChannel.MapMode.READ_ONLY, startOffset, declaredLength)
    }

    fun getEmbedding(faceBitmap: Bitmap): FloatArray {
        val resized = Bitmap.createScaledBitmap(
            faceBitmap,
            INPUT_SIZE,
            INPUT_SIZE,
            true
        )

        val inputBuffer =
            ByteBuffer.allocateDirect(1 * INPUT_SIZE * INPUT_SIZE * 3 * 4)
        inputBuffer.order(ByteOrder.nativeOrder())

        val intValues = IntArray(INPUT_SIZE * INPUT_SIZE)
        resized.getPixels(
            intValues,
            0,
            INPUT_SIZE,
            0,
            0,
            INPUT_SIZE,
            INPUT_SIZE
        )

        var pixelIndex = 0
        for (i in 0 until INPUT_SIZE) {
            for (j in 0 until INPUT_SIZE) {
                val pixel = intValues[pixelIndex++]

                inputBuffer.putFloat(((pixel shr 16 and 0xFF) - 127.5f) / 128f)
                inputBuffer.putFloat(((pixel shr 8 and 0xFF) - 127.5f) / 128f)
                inputBuffer.putFloat(((pixel and 0xFF) - 127.5f) / 128f)
            }
        }

        val outputBuffer = TensorBuffer.createFixedSize(
            intArrayOf(1, EMBEDDING_SIZE),
            org.tensorflow.lite.DataType.FLOAT32
        )

        interpreter.run(inputBuffer, outputBuffer.buffer.rewind())

        return outputBuffer.floatArray
    }
}
