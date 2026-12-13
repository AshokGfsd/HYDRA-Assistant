package com.hydra.assistant

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class AiConfig(val url: String, val token: String, val enabled: Boolean, val remoteSpeech: Boolean) {
    fun valid(): Boolean = runCatching {
        val u = URI(url)
        u.scheme == "https" && !u.host.isNullOrBlank() && u.userInfo == null && u.query == null && u.fragment == null && token.length in 16..512 && !token.any { it.isWhitespace() }
    }.getOrDefault(false)
    companion object {
        private const val ALIAS = "hydra_gateway_token"
        private fun key(): SecretKey {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            }.generateKey()
        }
        fun load(context: Context): AiConfig {
            val p = context.getSharedPreferences("hydra_ai", Context.MODE_PRIVATE)
            val token = runCatching {
                val data = Base64.decode(p.getString("secret", "").orEmpty(), Base64.NO_WRAP)
                if (data.size <= 12) "" else {
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data.copyOfRange(0,12)))
                    String(cipher.doFinal(data.copyOfRange(12,data.size)), Charsets.UTF_8)
                }
            }.getOrDefault("")
            return AiConfig(p.getString("url", "").orEmpty(), token, p.getBoolean("enabled", false), p.getBoolean("speech", false))
        }
        fun save(context: Context, config: AiConfig) {
            require(!config.enabled || config.valid())
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val secret = Base64.encodeToString(cipher.iv + cipher.doFinal(config.token.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
            check(context.getSharedPreferences("hydra_ai", Context.MODE_PRIVATE).edit()
                .putString("url", config.url).putString("secret", secret).putBoolean("enabled", config.enabled).putBoolean("speech", config.remoteSpeech).commit())
        }
    }
}
data class AiAnswer(val reply: String, val action: String, val language: String)
object AiClient {
    private suspend fun request(config: AiConfig, path: String, body: ByteArray? = null, type: String = "application/json", headers:Map<String,String> = emptyMap()): JSONObject = withContext(Dispatchers.IO) {
        require(config.valid())
        val conn = URI(config.url + path).toURL().openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects = false; conn.connectTimeout = 4000; conn.readTimeout = if(path=="/v1/vision")100000 else 45000
            conn.setRequestProperty("Authorization", "Bearer " + config.token)
            conn.setRequestProperty("Accept", "application/json")
            headers.forEach{(name,value)->conn.setRequestProperty(name,value)}
            if (body != null) {
                conn.requestMethod = "POST"; conn.doOutput = true; conn.setRequestProperty("Content-Type", type)
                conn.setFixedLengthStreamingMode(body.size); conn.outputStream.use { it.write(body) }
            }
            if (conn.responseCode !in 200..299) error("Gateway HTTP ${conn.responseCode}")
            val bytes = conn.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buf = ByteArray(4096)
                while (true) { val n = input.read(buf); if (n < 0) break; if (output.size()+n > 65536) error("Response too large"); output.write(buf,0,n) }
                output.toByteArray()
            }
            JSONObject(String(bytes, Charsets.UTF_8))
        } finally { conn.disconnect() }
    }
    /** Neural speech from the gateway's /v1/tts. Returns WAV bytes, or null so the caller falls back to Android TTS. */
    suspend fun speech(config: AiConfig, text: String, language: String?): ByteArray? = withContext(Dispatchers.IO) {
        if (!config.valid() || text.isBlank()) return@withContext null
        val conn = runCatching { URI(config.url + "/v1/tts").toURL().openConnection() as HttpsURLConnection }.getOrNull() ?: return@withContext null
        try {
            val body = JSONObject().put("text", text.take(600)).apply { if (language != null) put("language", language) }.toString().toByteArray(Charsets.UTF_8)
            conn.instanceFollowRedirects = false; conn.connectTimeout = 4000; conn.readTimeout = 30000
            conn.requestMethod = "POST"; conn.doOutput = true
            conn.setRequestProperty("Authorization", "Bearer " + config.token)
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "audio/wav")
            conn.setFixedLengthStreamingMode(body.size); conn.outputStream.use { it.write(body) }
            if (conn.responseCode !in 200..299) return@withContext null
            conn.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) { val n = input.read(buf); if (n < 0) break; if (output.size() + n > 8 * 1024 * 1024) return@withContext null; output.write(buf, 0, n) }
                output.toByteArray().takeIf { it.size > 44 && String(it, 0, 4, Charsets.US_ASCII) == "RIFF" }
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null
        } finally { conn.disconnect() }
    }
    suspend fun health(config: AiConfig): String {
        val res = request(config, "/v1/health")
        return "Connected · ${res.optString("model", "model")} · multilingual speech ${if (res.optBoolean("speech")) "available" else "off"}"
    }
    suspend fun vision(config:AiConfig,jpeg:ByteArray,question:String):String {
        require(jpeg.size in 16..1000000)
        require(question.isNotBlank()&&question.length<=500)
        val payload=JSONObject().put("image",Base64.encodeToString(jpeg,Base64.NO_WRAP)).put("question",question)
        return request(config,"/v1/vision",payload.toString().toByteArray(Charsets.UTF_8)).getString("reply").trim().take(3000)
    }
    suspend fun chess(config:AiConfig,fen:String,moves:List<String>,op:String="position",move:String=""):ChessPosition{
        require(fen.length in 1..160 && moves.size<=200 && moves.all{ChessBoard.uci.matches(it)})
        require(op in setOf("position","move","analyze") && if(op=="move")ChessBoard.uci.matches(move) else move.isEmpty())
        val body=JSONObject().put("fen",fen).put("moves",org.json.JSONArray(moves)).put("op",op).put("move",move)
        val res=request(config,"/v1/chess",body.toString().toByteArray(Charsets.UTF_8))
        fun list(key:String):List<String>{
            val arr=res.getJSONArray(key);require(arr.length()<=256)
            return (0 until arr.length()).map{arr.getString(it)}
        }
        val p=ChessPosition(res.getString("fen"),list("moves"),list("legal"),res.getString("status").take(180),
            res.getString("suggestion"),res.getString("suggestion_san").take(32),res.getString("last_san").take(32))
        ChessBoard.validate(p,if(op=="move")moves+move else moves)
        return p
    }
    data class Route(val mode:String,val reply:String)
    suspend fun route(config:AiConfig,text:String,context:String):Route{
        val body=JSONObject().put("text",text.take(1200)).put("context",context.take(500))
        val res=request(config,"/v1/route",body.toString().toByteArray(Charsets.UTF_8))
        val mode=res.getString("mode");require(mode in setOf("chat","action","clarify"))
        return Route(mode,res.getString("reply").take(1000))
    }
    suspend fun plan(config: AiConfig, text: String, context: String, screen:Boolean=false): AgentPlan {
        val body=JSONObject().put("text",text.take(1200)).put("context",context.take(500))
        if(screen)body.put("capabilities",org.json.JSONArray().put("screen"))
        val res=request(config,"/v1/plan",body.toString().toByteArray(Charsets.UTF_8))
        val steps=res.getJSONArray("steps")
        require(steps.length()<=ActionRegistry.MAX_STEPS)
        val plan=AgentPlan(res.getString("reply").take(1000),(0 until steps.length()).map{i->
            val s=steps.getJSONObject(i)
            require(s.keys().asSequence().toSet()==setOf("tool","target","text"))
            AgentStep(s.getString("tool"),s.getString("target"),s.getString("text"))
        })
        require(AgentPolicy.validate(plan.steps)==null)
        return plan
    }
    suspend fun ask(config: AiConfig, text: String): AiAnswer {
        val res = request(config, "/v1/intent", JSONObject().put("text", text.take(1200)).toString().toByteArray(Charsets.UTF_8))
        return AiAnswer(res.getString("reply").take(1000), res.getString("action"), res.optString("language", "en"))
    }
    suspend fun transcribe(config: AiConfig, pcm: ByteArray, phrases:List<String> = emptyList(), language:SpeechLanguage=SpeechLanguage.AUTO): String {
        require(pcm.size in 6400..256000 && pcm.size % 2 == 0)
        val bias=Base64.encodeToString(org.json.JSONArray(phrases.take(16)).toString().toByteArray(Charsets.UTF_8),Base64.NO_WRAP)
        val lang=when(language){SpeechLanguage.ENGLISH->"en";SpeechLanguage.TAMIL->"ta";SpeechLanguage.AUTO->"auto"}
        return request(config, "/v1/transcribe", pcm, "application/octet-stream",mapOf("X-Hydra-Bias" to bias,"X-Hydra-Language" to lang)).getString("text").trim().take(1200)
    }
}
