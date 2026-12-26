package io.github.chenlongapps.modelatlas.data.remote.atlas

import androidx.test.platform.app.InstrumentationRegistry
import coil3.imageLoader
import coil3.request.ErrorResult
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import okhttp3.OkHttpClient
import org.junit.Assume.assumeTrue
import org.junit.Test

class LogoLiveSmokeTest {
    @Test fun publishedIndexAndImages() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveLogos") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val http = AtlasHttpSource(OkHttpClient())
        val raw = http.download(ATLAS_BASE_URL + "manifest.json", ATLAS_MANIFEST_LIMIT)
        val header = decodeAtlasJson<AtlasManifest>(raw)
        val file = AtlasJson.decodeFromJsonElement<AtlasFile>(header.logoFiles!!.jsonObject.getValue("logos.json"))
        val data = http.download(ATLAS_BASE_URL + "logos.json", file.size.toInt())
        check(data.sha256() == file.sha256)
        val catalog = LogoCatalog.parse(data)
        for (logo in listOf(catalog.model("google/gemini-2.5-pro")!!.light, catalog.providers["orcarouter"]!!.light,
            catalog.providers["openai"]!!.dark)) {
            val result = context.imageLoader.execute(logo.request(context, 180))
            if (result is ErrorResult) throw result.throwable
        }
    }
}
