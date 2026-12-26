package io.github.chenlongapps.modelatlas.data.remote.atlas

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

internal data class LogoImage(val path: String, val sha256: String, val darkBase: Boolean)

internal data class LogoAsset(val light: LogoImage, val dark: LogoImage = light)

internal class LogoCatalog(
    private val models: Map<String, LogoAsset?>,
    private val labs: Map<String, LogoAsset?>,
    val providers: Map<String, LogoAsset?>,
    val benchmarks: Map<String, LogoAsset?>,
) {
    fun model(id: String?): LogoAsset? {
        if (id == null) return null
        // 显式 null 也是上游解析结果。仅索引之外的新模型按规范 ID 查询机构。
        return if (id in models) models[id] else labs[id.substringBefore('/', "")]
    }

    companion object {
        val Empty = LogoCatalog(emptyMap(), emptyMap(), emptyMap(), emptyMap())

        fun parse(bytes: ByteArray): LogoCatalog {
            val index = decodeAtlasJson<LogoIndexDto>(bytes)
            require(index.schema == 1)
            val assets = index.logos.mapValues { (_, dto) -> dto.asset() }
            fun resolve(table: Map<String, String?>) = table.mapValues { (_, id) -> id?.let(assets::getValue) }
            return LogoCatalog(resolve(index.models), resolve(index.labs), resolve(index.providers), resolve(index.benchmarks))
        }
    }
}

@Serializable
private class LogoIndexDto(
    @SerialName("schema_version") val schema: Int,
    val logos: Map<String, LogoDto>,
    val models: Map<String, String?>,
    val labs: Map<String, String?>,
    val providers: Map<String, String?>,
    val benchmarks: Map<String, String?>,
)

private val logoPath = Regex("logos/(models|organizations|benchmarks)/[a-z0-9-]+\\.(svg|png)")
internal val logoDigest = Regex("[0-9a-f]{64}")

@Serializable
private class LogoDto(
    val file: String,
    val sha256: String,
    @SerialName("preferred_background") val background: String? = null,
    val variants: Map<String, String> = emptyMap(),
    @SerialName("variant_info") val info: Map<String, AtlasFile> = emptyMap(),
) {
    fun asset(): LogoAsset {
        fun image(path: String, hash: String, dark: Boolean): LogoImage {
            require(logoPath.matches(path) && logoDigest.matches(hash))
            return LogoImage(path, hash, dark)
        }
        val base = image(file, sha256, background == "dark")
        fun variant(key: String) = variants[key]?.let { image(it, info.getValue(key).sha256, key == "dark") } ?: base
        return LogoAsset(variant("light"), variant("dark"))
    }
}
