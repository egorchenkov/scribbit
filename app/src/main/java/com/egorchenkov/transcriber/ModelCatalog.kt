package com.egorchenkov.transcriber

import org.json.JSONObject
import java.net.URI
import java.net.URL
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.time.LocalDate
import java.util.Base64
import javax.net.ssl.HttpsURLConnection

/** Only data for the exact runtimes and local filenames that ship with this APK. */
object ModelLayouts {
    data class Layout(val contract: String, val names: List<String>)
    private val tiny = Layout("tiny-v10", listOf("model.tzf", "silero_vad.onnx"))
    private val ctc = listOf("model.int8.onnx", "tokens.txt")
    val all = mapOf(
        "gigaam_v3_ru" to Layout("nemo-ctc-v3", ctc),
        "gigaam_multi" to Layout("nemo-ctc-multi-71", ctc),
        "tinyasr_ru" to tiny,
        "tinyasr_uz" to tiny,
        "whisper_small" to Layout("whisper-small", listOf("encoder.int8.onnx", "decoder.int8.onnx", "tokens.txt")),
        "diarization" to Layout("pyannote3-titanet", listOf("segmentation.int8.onnx", "embedding.onnx")),
    )
}

data class PackageFile(val name: String, val url: String, val bytes: Long, val decoded: TinyPackage)
data class ModelRelease(
    val date: String,
    val files: List<PackageFile>,
    val notes: Map<String, String>,
) {
    val identity = files.joinToString("-") { it.decoded.sha256 }
    private val traffic = files.sumOf { it.bytes }
    val sizeMb = ((traffic + 1048575) / 1048576).toInt()

    // External app files and private files typically share the same volume.
    fun fits(privateFree: Long, downloadFree: Long): Boolean =
        privateFree >= traffic + files.sumOf { it.decoded.size } + 8L * 1024 * 1024 && downloadFree >= traffic
}

class AppUpdateRequired : Exception()

data class ModelCatalog(val sequence: Long, val releases: Map<String, ModelRelease>) {
    fun checkAfter(previous: ModelCatalog) {
        require(sequence >= previous.sequence)
        if (sequence == previous.sequence) require(this == previous)
        previous.releases.forEach { (id, old) ->
            val next = releases.getValue(id)
            require(next.date >= old.date)
            require(next.identity == old.identity || next.date > old.date)
        }
    }

    companion object {
        const val LIMIT = 65536
        const val ADDRESS = "https://raw.githubusercontent.com/egorchenkov/scribbit/main/app/src/main/assets/catalog-v1.json"
        private val digest = Regex("[0-9a-f]{64}")
        private val path = Regex("/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+/resolve/[0-9a-f]{40}/[A-Za-z0-9_./-]+")

        fun fetch(): ByteArray {
            val connection = URL(ADDRESS).openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10000
                connection.readTimeout = 15000
                connection.useCaches = false
                connection.setRequestProperty("Accept-Encoding", "identity")
                require(connection.responseCode == 200 && connection.contentLengthLong <= LIMIT)
                return connection.inputStream.use { input ->
                    val bytes = ByteArray(LIMIT + 1)
                    var n = 0
                    while (n <= LIMIT) {
                        val count = input.read(bytes, n, bytes.size - n)
                        if (count < 0) break
                        n += count
                    }
                    require(n <= LIMIT)
                    bytes.copyOf(n)
                }
            } finally {
                connection.disconnect()
            }
        }

        fun verify(bytes: ByteArray, key: ByteArray, appVersion: Int): ModelCatalog {
            require(bytes.size <= LIMIT)
            val envelope = JSONObject(bytes.toString(Charsets.UTF_8))
            val payload = Base64.getDecoder().decode(envelope.getString("payload"))
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(key)))
            verifier.update(payload)
            require(verifier.verify(Base64.getDecoder().decode(envelope.getString("signature"))))
            val data = JSONObject(payload.toString(Charsets.UTF_8))
            val serial = data.getLong("sequence")
            require(serial > 0 && data.getInt("minApp") > 0)
            if (data.getInt("minApp") > appVersion || data.getInt("schema") != 1) throw AppUpdateRequired()
            val models = data.getJSONObject("models")
            val releases = ModelLayouts.all.mapValues { (id, layout) ->
                val pkg = models.getJSONObject(id)
                if (pkg.getString("contract") != layout.contract) throw AppUpdateRequired()
                val date = LocalDate.parse(pkg.getString("date")).toString()
                val notes = listOf("ru", "uz", "en").associateWith {
                    pkg.getJSONObject("notes").getString(it).also { note -> require(note.length in 1..500) }
                }
                val items = pkg.getJSONArray("files")
                require(items.length() == layout.names.size)
                val files = layout.names.mapIndexed { i, name ->
                    val file = items.getJSONObject(i)
                    require(file.getString("name") == name)
                    val link = file.getString("url")
                    val uri = URI(link)
                    require(uri.scheme == "https" && uri.rawAuthority == uri.host && uri.rawQuery == null &&
                        uri.rawFragment == null && uri.normalize() == uri)
                    require((uri.host == "huggingface.co" && path.matches(uri.rawPath)) ||
                        (uri.host == "github.com" && uri.rawPath.startsWith("/k2-fsa/sherpa-onnx/releases/download/")))
                    val length = file.getLong("size")
                    val download = file.getLong("bytes")
                    val hash = file.getString("sha256")
                    require(length in 1..536870912L && download in 1..536870912L && digest.matches(hash))
                    PackageFile(name, link, download, TinyPackage(length, hash))
                }
                ModelRelease(date, files, notes)
            }
            return ModelCatalog(serial, releases)
        }
    }
}
