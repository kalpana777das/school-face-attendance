package org.school.gateface

import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.*

object ServerClient {

    // 🔴 CHANGE ONLY IP IF PC IP CHANGES
    private const val BASE_URL = "http://192.168.0.120:8000"

    private val client = OkHttpClient()

    // --------------------------------------------------
    // SEND FACE EMBEDDING (ENTRY / EXIT)
    // --------------------------------------------------
    fun sendEmbedding(
        embedding: FloatArray,
        mode: String,
        callback: (String, String?) -> Unit
    ) {
        try {
            val json = JSONObject()
            json.put("mode", mode.uppercase())


            val arr = JSONArray()
            embedding.forEach { arr.put(it.toDouble()) }
            json.put("embedding", arr)

            val time = SimpleDateFormat(
                "yyyy-MM-dd HH:mm:ss",
                Locale.getDefault()
            ).format(Date())

            json.put("timestamp", time)

            val body = json.toString()
                .toRequestBody("application/json".toMediaType())

            val request = Request.Builder()
                .url("$BASE_URL/scan")
                .post(body)
                .build()

            client.newCall(request).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    callback("ERROR", null)
                }

                override fun onResponse(call: Call, response: Response) {
                    val res = response.body?.string() ?: ""
                    val obj = JSONObject(res)

                    val status = obj.optString("status", "ERROR")
                    val name = obj.optString("name", null)

                    callback(status, name)
                }
            })

        } catch (e: Exception) {
            callback("ERROR", null)
        }
    }

    // --------------------------------------------------
    // GET LIVE ENTRY / EXIT COUNTS
    // --------------------------------------------------
    fun getStats(callback: (Int, Int) -> Unit) {
        val request = Request.Builder()
            .url("$BASE_URL/stats")
            .get()
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                // Ignore silently (network hiccup)
            }

            override fun onResponse(call: Call, response: Response) {
                response.body?.string()?.let {
                    val json = JSONObject(it)
                    val entry = json.optInt("entry_count", 0)
                    val exit = json.optInt("exit_count", 0)
                    callback(entry, exit)
                }
            }
        })
    }
}
